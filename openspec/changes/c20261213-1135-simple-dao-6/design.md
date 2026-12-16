# Simple DAO 6.0.0 设计草案

## Context

基线为 4.4.0 的 `14d143e5`。当前 `ConditionBuilderImpl` 合成通用注解，`ExprUtils` 生成片段，`SelectDaoImpl` 分别收集各子句的参数，`JpaDaoImpl` 绑定并执行。新增一个条件统计时，表达式和参数容易在排序、计数等分支中失配。

## Goals / Non-Goals

以注解为主、Java 函数扩展为辅。用同一棵表达式树描述条件、聚合和赋值。首期保留现有模块边界、JPA 事务及 Hibernate 方言，不自建 SQL 解析器、不同时重写所有模块。

## Decisions

业务写法以[用户手册](../../../docs/simple-dao-6-guide.md)为准。交付前先对照[功能测试矩阵](test-plan.md)和[基准](benchmark.md)。下方展示输入与结果分离的变体。

### 1. 先确定业务写法

下面是拟议的 6.0 API。查询对象提供输入参数，结果模型声明分组和指标。普通注解和附加条件沿用现有调用习惯。

```java
@TargetOption(entityClass = Order.class, alias = "o")
class OrderQuery {
    @Gte("createdAt") LocalDateTime start;
    @Ignore @CtxVar BigDecimal minAmount;
}

class OrderStats {
    @GroupBy String orgId;
    @Count Long total;
    @Sum(value = "amount", when = @When(and = @And(
        value = @C(value = "deleted", param = "false"),
        or = @Or2(
            value = @C(value = "status", param = "PAID"),
            and = @And3({
                @C(value = "status", param = "DONE"),
                @C(value = "amount", op = Op.Gt, paramRef = "minAmount")
            })
        )
    )))
    BigDecimal qualifiedAmount;
}

OrderQuery req = new OrderQuery();
req.minAmount = new BigDecimal("100");
Consumer<SelectDao<Order>> extra = q -> q.eq(Order::getEnabled, true);
List<OrderStats> rows = dao.findByQueryObj(OrderStats.class, req, extra);
```

等价的指标写法是 `@Sum(value = "amount", whenExpr = "o.deleted = false and (o.status = 'PAID' or (o.status = 'DONE' and o.amount > :minAmount))")`。比较时使用字符串映射的状态字段。复杂表达式继续用当前查询语言。只有结构化条件需要构造成可遍历的比较节点，手写谓词作为带参数的独立表达式保存。

### 2. 每个阶段只做一件事

| 阶段 | 所属位置 | 输入与输出 | 约束 |
|---|---|---|---|
| 声明 | annotations | 字段、方法、类上的可重复注解 | 每个操作独立保留 domain、value、jsonPath、condition |
| 解析 | core 元数据 | 类型 → 字段与操作定义列表 | 区分继承、同名字段、类加载器，缓存静态信息 |
| 绑定 | core 执行上下文 | 定义与本次请求 → 有类型的操作 | 先执行请求初始化，显式传递请求和结果模型的变量作用域 |
| 组合 | core 查询模型 | 注解和 Lambda → 不可变查询快照 | 回调只执行一次，树中不保存可变构建器 |
| 规则 | core 策略 | 快照与可信上下文 → 受约束的快照 | 业务 OR 不能改变外层强制条件，写入同时校验目标值 |
| 渲染 | JPA 适配层 | 快照 → HQL 或 SQL 及绑定表 | 一次遍历同时产生语句和参数，方言交给 Hibernate |
| 执行 | JPA 及映射 | 语句与参数 → 实体、DTO 或分页结果 | 捕获错误时保留操作来源，遵循原事务边界 |

新增比较操作时，先定义操作符、参数数量和类型规则，分别提供注解和 Lambda 入口，共用一个渲染实现及一组测试。构建器不再针对每种统计函数重复拼装 CASE。

### 3. 核心模型与作用域

- 一个字段对应多个操作。每个操作记录来源、目标字段、操作符、参数来源、条件和输出别名。比如同一个 nickname 既能更新 profile 的路径，也能比较 history 的另一个路径。
- 参数来源包括字段值、常量、上下文引用、表达式和无参操作。保留现有 `@C` 默认值，拟新增 `String[] param() default {}` 与 `String paramRef() default ""`。新属性都未设置时，普通字段仍沿用原行为。内层 CASE 条件不读取外层指标值。
- 比较、合取、析取、取反统一组成条件树。WHERE 作用于输入行，WHEN 作用于单个指标，HAVING 作用于分组。注解的 condition 仅控制当前操作是否启用。语句缓存不得携带真实参数或权限结果。
- `@When` 允许简单 `value` 数组默认 AND，或一个 and / or 根。组合只走 And → Or2 → And3 或 Or → And2 → Or3。各组支持 not，父组的逻辑同时作用于自身的 C 和所有子组。Java 禁止注解循环引用，故使用有限层级。编程式条件树无需层号。
- 分组分页从同一快照派生计数，保留 WHERE、强制条件、GROUP BY、HAVING，去掉纯排序和分页。集合抓取保留现有 ID 分页、分批抓取、顺序及重复 ID 语义。每条派生语句单独分配参数。

### 4. 逻辑与通用 CASE

按[逻辑组规范](specs/logic-groups/spec.md)注册具名组，校验后将操作路由到目标组。去掉跨字段逻辑栈和 END。上下文按本次请求绑定，父组停用时不触发子组兜底或必需值校验。操作显式归组后只看其目标祖先链。

fieldCases 和 paramCases 保留有序候选，取第一个启用的 Case。Case.Branch 的 when 和 then 为字符串表达式，按声明顺序匹配。普通 CASE 不引用结构化 When。字段依次解析域、路径、CASE、fieldExpr。参数依次解析来源、类型、CASE、paramExpr。引用 `C.ORIGIN_EXPR` 时放回该步骤输入的字段或参数表达式，重复引用的参数按最终渲染位置绑定。paramExpr 含该常量时可包装 param 或 paramRef，否则作为独立来源。统计 when 或 whenExpr 包裹最终操作数后才聚合。

变量与安全模式的用户行为见[临时传值](../../../docs/simple-dao-6-guide.md#本次查询传变量)和[安全查询与写入](../../../docs/simple-dao-6-guide.md#安全查询与写入)。6.0 默认按 DAO 操作传递上下文。核心查询、计数、子查询、回调和写入不依赖 `ThreadLocal` 传递业务变量或租户身份。受信策略提供身份与授权范围，普通变量不能覆盖。静态缓存不保存请求值。旧系统如有必要，可在接入层显式读取指定变量，转换为本次操作的输入。该约定不改变 Spring 事务和 JPA 的资源管理。

6.0.0 构建与运行的最低版本为 JDK 25，编译固定使用 `--release 25`。接入层使用正式 API `ScopedValue` 绑定不可变身份快照，集合属性也要防止外部修改。认证入口持有私有键，DAO 通过只读 `DaoContextProvider` 在操作开始时读取一次，后续步骤复用操作上下文。作用域绑定不进入公共 API，核心模块不依赖预览特性。普通线程池由可信入口重新绑定，不透明复制上下文。详见[身份自动注入](../../../docs/simple-dao-6-guide.md#当前用户租户和组织如何自动注入)。

单变量入口统一为 `withCtxVar`。第一稿按手册约定验证主请求引用、变量优先级与写入上限。常量名及批量上限方法签名在编译样例时复核，内部实现另行设计。

### 5. 交付与回退

首个里程碑用同一数据集执行旧 whenExpr、新结构化注解和编程式查询，对照结果、参数类型、查询次数与总数。按功能逐步迁移到现有入口，旧引擎保持可独立运行。每次迁移明确支持清单，未支持的组合在执行前报告。迁移期间按入口显式选择实现，禁止运行出错后自动改用旧引擎再执行写操作。

## Risks / Trade-offs

- 指标别名冲突、隐式字段匹配和空集合语义最容易造成静默差异。先固定 4.4 行为，再对明确的破坏性变更单独给出迁移示例。
- 先保留现有 Consumer 适配器，逐步增加受限的条件构建接口。新旧接口的最终名称、是否拆出独立 API 模块在首个可运行样例验证后决定。
- PostgreSQL 是首个真实数据库验收环境，H2 用于已有分页测试。其他数据库逐项记录实测能力。性能对比固定 JDK、数据量、预热方式和 SQL 数量，分别记录构建开销与数据库执行耗时。
