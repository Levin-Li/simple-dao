# Simple DAO 6.0.0 产品设计第一稿

先阅读 [6.0 用户手册](../../../docs/simple-dao-6-guide.md)。每项设计先说明用户如何调用、看到什么结果，再确定实现。

## 第一稿范围

2026-12-13 定稿。第一稿固定用户可观察的行为和主要写法，供后续编写契约测试。现有代码仍为 4.4 基线，未发布 6.0 构件。

1. 普通查询只需请求 DTO 和一次 DAO 调用。字段默认 AND，同一输入搜多列只需给字段加 OR。
2. 基础请求不够用，优先组合第二个注解对象。参数变化用 withCtxVar，条件结构随运行时变化才用 Java 回调。事务交给 Spring。
3. 稳定的入口沿用 findByQueryObj、findPagingDataByQueryObj 和 selectFrom。第一稿不再要求使用者学习另一套同义的 query/apply/list 调用。
4. 同字段多操作、具名父子组、强制范围、CASE、JSON、聚合、分页和安全写入按手册及验收场景对照。新语法与 4.4 的差异必须附迁移方式。

本轮按[易用性走查](test-plan.md#易用性走查)审阅文档。尚需在正式实现前验证示例可编译、收集真实读者试用反馈并采集基线。关联查询、子查询、Repository 和生成器的完整迁移教程随各自阶段补齐，沿用 4.4 的回归清单。

## Why

4.4.0 已覆盖业务需要，但注解映射、条件计算、SQL 拼接、参数收集散落在多个构建器中。例如同一个聚合指标在 SELECT、HAVING、ORDER BY 中重复出现时，每处都得单独维护绑定顺序。6.0 以操作为单位统一这些规则，让新增能力只需实现一次。

## What Changes

- 保留 DTO 注解作为首选入口，每个操作独立持有目标字段、域、JSON 路径、启用条件和参数来源。Lambda 可补充或单独构建相同操作。
- **BREAKING** 6.0 取消依赖字段顺序的逻辑边界。移除 END、DaoLogicGroup、autoClose 和 containCurrentField。类级 AND / OR 定义组，字段级只控制当前成员。用 fieldExpr 和 paramExpr 替换 Func，保留通用 CASE。
- 先打通一条可执行的统计查询，包含三层 AND / OR、指标级 CASE、分组计数和真实 JPA 执行。再逐步迁移普通查询、写入和生成器。
- 以 4.4.0 的 `14d143e5` 为对照，保留 `whenExpr`。新旧实现分别运行相同用例，按功能切换，避免在同一业务请求上执行两次写入。

## Capabilities

### New Capabilities

- `operation-model` 统一注解和编程式操作、绑定、约束与执行规则。
- `conditional-aggregation` 提供结构化条件聚合及与表达式入口一致的统计语义。
- `logic-groups` 定义局部组合、显式归属、父子关系、空组与错误行为。

### Modified Capabilities

4.4 维护线继续保留原接口。6.0 以等价业务结果为迁移基线，明确列出的语法变化需要迁移并重新编译。

## Impact

涉及 annotations、core、JPA、starter、生成器和示例。保留 Hibernate 方言和现有依赖。第一稿确定使用方式和验收行为。版本号、制品坐标、发布日期及未列明的接口变化不在本次范围。

评审顺序为[使用案例](../../../docs/simple-dao-6-guide.md)、[逻辑组规则](specs/logic-groups/spec.md)、[操作规范](specs/operation-model/spec.md)、[条件聚合规范](specs/conditional-aggregation/spec.md)、[功能测试](test-plan.md)、[测试基准](benchmark.md)、[架构设计](design.md)、[实施清单](tasks.md)。

## 后续候选，暂不纳入第一稿验收

下面是待评审的新增能力，方法名尚未确定。它们应当能直接复用手册 U10 的基础请求、附加 DTO 和回调。

| 业务问题 | 建议入口 | 希望省掉的工作 |
|---|---|---|
| 是否存在匹配的物料 | `exists()` | 只取是否命中，不为判断存在加载实体或统计全部记录 |
| 无限滚动是否还有下一页 | `slice(pageSize)` | 取至多一条额外记录判断下一页，返回前去掉它，免查总数 |
| 时间相同的记录如何稳定翻页 | `seekAfter(cursor, pageSize)` | 用业务排序键和唯一主键定位下一页，避免深分页跳过大量记录 |
| 为什么某个查询条件没生效 | `explain()` | 本地显示条件来源、所属组、跳过原因和参数类型，默认不显示值，不执行数据库查询 |

优先评审 exists 和 slice。列表若因关联查询发生去重，slice 必须在与列表相同的分页单位上判断下一页。游标须匹配当前筛选、排序和数据范围，不能替代每次请求的授权校验。
