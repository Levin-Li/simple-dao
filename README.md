# Simple DAO

**6.0.0 环境要求**　构建和运行均需 JDK 25 或更高版本。Maven 使用 `--release 25` 编译，无需启用预览功能。

本分支的 DAO 模块和生成器统一使用 `6.0.0-SNAPSHOT`。尚未发布时，先在本地从仓库根构建所需模块。首次检出若缺少 `simple-dao-code-gen-example/pom.xml`，从 `simple-dao-code-gen/template/pom.xml` 复制到该位置。切换分支后请核实示例 POM 中的 `levin.simple-dao.version`，保留自己的示例工程设置。现有 4.3 应用继续使用 4.3.0 分支，无需随本次调整升级。

**[6.0 用户手册 · 设计第一稿](docs/simple-dao-6-guide.md)** 从两个筛选条件开始，逐步学会多列搜索、[多个名称或ID模糊匹配](docs/simple-dao-6-guide.md#多个名称或id模糊匹配)、分页和查询扩展。6.0 尚未发布，当前可运行的用法见 [4.x 手册](manual.md)。

**[JSON 场景速查](docs/simple-dao-6-guide.md#json-场景速查)** 覆盖实体映射、数组筛选、空值、报表和乐观锁更新。例如用 `@Eq(value = "profile", jsonPath = "$.city")` 筛选城市。6.0 分支的通用投影优先返回标量，迁移前请检查下游是否重复解码。各场景的[验证范围](docs/simple-dao-6-guide.md#json-排查与验证)见手册。

[![JitPack](https://www.jitpack.io/v/Levin-Li/simple-dao.svg)](https://www.jitpack.io/#Levin-Li/simple-dao)

**Simple DAO 是一个面向 Java 业务系统的 DAO 增强框架：把查询、分页、排序、更新、删除、统计、多表关联和代码生成都收敛到“请求 DTO + 注解”里。**

一句话：**你写请求对象，Simple DAO 负责把它变成可执行的 JPA/原生 SQL 查询；你保留 SQL 思维，但不用反复写样板代码。**

如果你的项目里经常出现这些场景，Simple DAO 会非常有吸引力：

- 列表页一个接口十几个筛选条件，`if (xxx != null)` 拼半天。
- 为了一个查询 DTO，又写 Mapper XML、Repository 方法、Service 转换、分页包装。
- 后台管理模块里重复写“实体 CRUD + 查询请求 + 更新请求 + Controller”。
- 报表统计里到处散落 `group by`、`having`、`case when`。
- 多租户/组织/个人数据范围条件靠人工记得加，一漏就是数据泄露。

Simple DAO 的核心价值不是“换一个 ORM”，而是把业务系统里最常见、最烦、最容易写错的 DAO 样板工作标准化：

- **更快交付**：普通列表、分页、详情、更新、统计接口可以少写大量 Mapper/Repository/Service 拼装代码。
- **更好维护**：接口参数和查询逻辑在同一个 DTO 上，读代码时不用在 Controller、Service、Mapper、XML 之间来回跳。
- **更安全**：关键条件可以声明为必填，避免空条件被忽略后查全表、改全表、删全表。
- **更适合后台系统**：CRUD、筛选、分页、统计、数据权限、代码生成都是中后台项目的高频工作。

## 快速上手和完整操作手册

第一次接入项目，建议先用 Quick Start 跑通一个完整查询闭环：

**[5 分钟 Quick Start](./quickstart.md)**

想系统了解分页查询、唯一查询、唯一更新、JSON 数组追加、`condition` 内置变量、DAO 注解默认策略、防数据泄露、统计报表、原生查询和 JPA 查询，再阅读：

**[Simple DAO 完整操作手册](./manual.md)**

批量写入前请参阅[分批创建与事务边界](./manual.md#510-分批创建)。JSON 局部更新的路径限制见[JSON Path 例子](./manual.md#15-json-path-例子)。

## 30 秒看懂

把查询条件写进 DTO：

```java
@TargetOption(entityClass = User.class, alias = "u", resultClass = UserInfo.class)
@Data
@Accessors(chain = true)
public class QueryUserReq {

    @Contains(value = "name")
    String keyword;

    @Gte("score")
    Integer minScore;

    @Lte("score")
    Integer maxScore;

    @In("state")
    String[] states;

    @OrderBy(type = OrderBy.Type.Desc)
    LocalDateTime createTime;
}
```

服务层只做一件事：

```java
SimplePaging paging = new SimplePaging()
        .setPageIndex(1)
        .setPageSize(20)
        .setRequireTotals(true);

PagingData<UserInfo> page = dao.findPagingDataByQueryObj(
        UserInfo.class,
        new QueryUserReq()
                .setKeyword("Echo")
                .setMinScore(60)
                .setMaxScore(100)
                .setStates(new String[]{"A", "B"}),
        paging
);
```

这个 DTO 大致表达：

```sql
where name like ?
  and score >= ?
  and score <= ?
  and state in (?, ?)
order by createTime desc
limit ?, ?
```

更复杂的统计也可以写进 DTO：

```java
@TargetOption(entityClass = User.class, alias = "u", resultClass = UserStat.class)
@Data
public class UserStatReq {

    @GroupBy
    String state;

    @Count(alias = "userCnt")
    Long userCnt;

    @Avg(value = "score", havingOp = Op.Gt, alias = "avgScore")
    Integer avgScore = 80;
}
```

## 第一眼亮点

### 1. 一个 DTO 就能表达完整查询

传统写法通常是“请求 DTO + Service 判断 + Mapper/Repository 查询 + 结果转换”。Simple DAO 让 DTO 自己表达查询意图：

```java
@Contains("name")
String keyword;

@Gte("createTime")
Date beginTime;

@Lte("createTime")
Date endTime;

@OrderBy(type = OrderBy.Type.Desc)
Date createTime;
```

这几行就能表达名称模糊搜索、时间范围过滤和倒序排序。读者看到 DTO，就能立刻知道接口支持什么条件。

### 2. 查询 DTO 就是接口契约

在很多项目里，请求对象只是“参数袋子”，真正的查询逻辑藏在 Mapper、Repository 或 Service 里。Simple DAO 把筛选、排序、分页、统计、字段选择直接写在 DTO 上：

- 前端看到 DTO 字段，就知道能传什么参数。
- 后端看到 DTO 注解，就知道会生成什么查询。
- 同一个 DTO 可以被 Controller、Service、测试和代码生成复用。

### 3. 少写 SQL，但不是失控的魔法

Simple DAO 不是让你完全不懂 SQL，而是把常见 SQL 结构映射成可读的 Java 注解：

- `@Contains` -> `like`
- `@Between` -> `between`
- `@In` -> `in`
- `@Update` -> `set`
- `@GroupBy`、`@Count`、`@Sum`、`@Avg` -> 统计报表
- `@JoinOption` -> 多表关联
- `@TargetOption(nativeQL = true)` -> 必要时切换原生 SQL

需要原生 SQL、JSON 函数或特殊优化时仍然可以写，只是普通业务查询不用每次都手搓。

### 4. 内置安全思路，减少“空条件变全表”的事故

多数条件注解默认会忽略空值，这对列表筛选很方便。但详情、删除、状态变更这类接口必须防止关键条件缺失。

Simple DAO 支持把关键条件声明成必填：

```java
@Eq(value = "tenantId", require = true)
String tenantId;

@Eq(value = "id", require = true)
Long id;
```

当 `tenantId` 或 `id` 为空时，框架会抛异常，而不是静默忽略条件。配合 DAO 安全模式，可以降低误查、误删、误更新和数据越权风险。

### 5. CRUD 可以生成，业务扩展保持清晰

`simple-dao-codegen` 可以基于实体生成默认服务、默认控制器、请求对象和项目模板。默认 CRUD 交给生成器，真正的业务方法写到 Biz 服务和 Biz 控制器里，避免每个实体都重复铺一套基础代码。

## 和常见方案对比

表格能说明定位，但不如代码直观。下面用几个业务系统里最常见的需求对比一下。

### 案例一：用户列表筛选 + 排序 + 分页

需求：按关键字模糊查询用户，按分数区间过滤，按状态过滤，按创建时间倒序分页。

Simple DAO 写法：查询条件直接长在请求 DTO 上，分页对象作为独立参数传给 DAO。

```java
@TargetOption(entityClass = User.class, alias = "u", resultClass = UserInfo.class)
@Data
@Accessors(chain = true)
public class QueryUserReq {

    @Contains("name")
    String keyword;

    @Gte("score")
    Integer minScore;

    @Lte("score")
    Integer maxScore;

    @In("state")
    String[] states;

    @OrderBy(type = OrderBy.Type.Desc)
    LocalDateTime createTime;
}
```

调用时基本没有查询拼装代码：

```java
SimplePaging paging = new SimplePaging()
        .setPageIndex(1)
        .setPageSize(20)
        .setRequireTotals(true);

PagingData<UserInfo> page = dao.findPagingDataByQueryObj(
        UserInfo.class,
        new QueryUserReq()
                .setKeyword("Echo")
                .setMinScore(60)
                .setMaxScore(100)
                .setStates(new String[]{"A", "B"}),
        paging
);
```

如果用原生 JPA Criteria，通常会变成这样：

```java
CriteriaBuilder cb = entityManager.getCriteriaBuilder();
CriteriaQuery<User> cq = cb.createQuery(User.class);
Root<User> root = cq.from(User.class);
List<Predicate> predicates = new ArrayList<>();

if (StringUtils.hasText(req.getKeyword())) {
    predicates.add(cb.like(root.get("name"), "%" + req.getKeyword() + "%"));
}
if (req.getMinScore() != null) {
    predicates.add(cb.greaterThanOrEqualTo(root.get("score"), req.getMinScore()));
}
if (req.getMaxScore() != null) {
    predicates.add(cb.lessThanOrEqualTo(root.get("score"), req.getMaxScore()));
}
if (req.getStates() != null && req.getStates().length > 0) {
    predicates.add(root.get("state").in(Arrays.asList(req.getStates())));
}

cq.where(predicates.toArray(new Predicate[0]));
cq.orderBy(cb.desc(root.get("createTime")));

List<User> list = entityManager.createQuery(cq)
        .setFirstResult((pageNo - 1) * pageSize)
        .setMaxResults(pageSize)
        .getResultList();
```

这段代码并不难，但每个列表页都会重复出现：判空、加条件、排序、分页、count 查询、结果转换都要再写一遍。

如果用 MyBatis-Plus，Wrapper 会简洁一些：

```java
LambdaQueryWrapper<User> wrapper = Wrappers.lambdaQuery(User.class)
        .like(StringUtils.hasText(req.getKeyword()), User::getName, req.getKeyword())
        .ge(req.getMinScore() != null, User::getScore, req.getMinScore())
        .le(req.getMaxScore() != null, User::getScore, req.getMaxScore())
        .in(req.getStates() != null && req.getStates().length > 0,
                User::getState,
                Arrays.asList(req.getStates()))
        .orderByDesc(User::getCreateTime);

IPage<User> page = userMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);
```

MyBatis-Plus 的问题不是不能写，而是这些 Wrapper 代码通常散在 Service 里。请求 DTO 是一份，查询构造又是一份，接口一多，重复逻辑还是会膨胀。

如果用 QueryDSL，类型安全更好：

```java
QUser user = QUser.user;
BooleanBuilder builder = new BooleanBuilder();

if (StringUtils.hasText(req.getKeyword())) {
    builder.and(user.name.contains(req.getKeyword()));
}
if (req.getMinScore() != null) {
    builder.and(user.score.goe(req.getMinScore()));
}
if (req.getMaxScore() != null) {
    builder.and(user.score.loe(req.getMaxScore()));
}
if (req.getStates() != null && req.getStates().length > 0) {
    builder.and(user.state.in(req.getStates()));
}

List<User> list = queryFactory
        .selectFrom(user)
        .where(builder)
        .orderBy(user.createTime.desc())
        .offset((long) (pageNo - 1) * pageSize)
        .limit(pageSize)
        .fetch();
```

QueryDSL 很强，但对普通列表页来说，DTO 和查询构造仍然是两套代码。Simple DAO 更适合把“接口入参”和“查询规则”合在一起，让列表接口更短、更直观。

### 案例二：状态变更必须只更新一条

需求：订单状态从 `WAIT_PAY` 改为 `PAID`，必须带租户 ID、订单号和乐观锁；如果没命中或命中多条，都应该失败。

Simple DAO 写法：

```java
@TargetOption(entityClass = Order.class)
@Data
public class PayOrderReq {

    @Eq(value = "tenantId", require = true)
    String tenantId;

    @Eq(value = "orderNo", require = true)
    String orderNo;

    @Eq(value = "state", require = true)
    String oldState = "WAIT_PAY";

    @Eq(value = "optimisticLock", require = true)
    Integer optimisticLock;

    @Update("state")
    String newState = "PAID";

    @Update(value = "payTime", paramExpr = "now()")
    Boolean setPayTime = true;
}
```

调用：

```java
dao.uniqueUpdateByQueryObj(req);
```

这里的重点是语义清楚：`uniqueUpdateByQueryObj` 不是“尽量更新”，而是“必须刚好更新一条”。0 条或多条都会抛异常，适合支付、审核、状态流转这类敏感操作。

如果手写 JPQL 或 SQL，通常要自己约束语义：

```java
int rows = entityManager.createQuery("""
        update Order o
           set o.state = :newState,
               o.payTime = current_timestamp
         where o.tenantId = :tenantId
           and o.orderNo = :orderNo
           and o.state = :oldState
           and o.optimisticLock = :optimisticLock
        """)
        .setParameter("newState", "PAID")
        .setParameter("tenantId", req.getTenantId())
        .setParameter("orderNo", req.getOrderNo())
        .setParameter("oldState", "WAIT_PAY")
        .setParameter("optimisticLock", req.getOptimisticLock())
        .executeUpdate();

if (rows != 1) {
    throw new IllegalStateException("Order update must affect exactly one row.");
}
```

这当然也能做，但每个关键更新都要手动记得三件事：必填条件、影响行数检查、异常语义。Simple DAO 把这些变成固定模式。

### 案例三：统计报表不是只能手写 SQL

需求：按订单状态统计订单数、订单金额、成功订单数、成功金额。

Simple DAO 可以用统计注解描述：

```java
@TargetOption(entityClass = Order.class, alias = "o", resultClass = OrderStat.class)
@Data
public class OrderStatReq {

    @GroupBy
    String state;

    @Count(alias = "orderCnt")
    Long orderCnt;

    @Sum(value = "amount", alias = "totalAmount")
    BigDecimal totalAmount;

    @Count(whenExpr = "o.state = 'SUCCESS'")
    Long successCnt;

    @Sum(value = "amount", whenExpr = "o.state = 'SUCCESS'")
    BigDecimal successAmount;
}
```

手写 SQL 通常是这样：

```sql
select state,
       count(*) as order_cnt,
       sum(amount) as total_amount,
       count(case when state = 'SUCCESS' then 1 else null end) as success_cnt,
       sum(case when state = 'SUCCESS' then amount else 0 end) as success_amount
  from t_order
 group by state
```

`whenExpr` 只控制当前指标的 CASE WHEN，所有订单仍参与总数和总金额统计。五种聚合的空值规则和动态参数示例见[条件统计](manual.md#125-case-条件统计)。

所以，Simple DAO 和这些框架不是简单替代关系：

- 遇到极致复杂 SQL，可以继续写原生 SQL。
- 已经在 JPA/Hibernate 项目里，可以直接增强动态查询能力。
- 已经用 MyBatis-Plus，也能把 Simple DAO 用在筛选、统计、代码生成更密集的模块。
- QueryDSL 适合复杂类型安全查询，Simple DAO 更适合业务接口快速落地和统一 DTO 约定。

Simple DAO 不试图替代所有数据库访问方案。它最适合：

- 中后台管理系统。
- 多实体 CRUD 密集型系统。
- 列表筛选和分页接口很多的业务项目。
- 有多租户、组织、个人数据范围要求的系统。
- 需要快速生成默认服务/控制器，再在业务层扩展的项目。

## 核心能力

生成请求对象的租户隔离、公共/共享查询及管理员视角规则见 [请求对象数据范围规则](simple-dao-code-gen/请求对象数据范围规则.md)。
租户用户更新、删除仅限自身租户；查询的公共/共享开关不授予跨租户写权限。

- 查询：`@Eq`、`@Contains`、`@Gt`、`@Gte`、`@Lt`、`@Lte`、`@In`、`@Between`。
- 选择列：`@Select`，支持映射到结果 DTO。
- 分页：DTO 内嵌 `Paging` 或单独传入 `PagingQueryReq`。
- 排序：`@OrderBy`、`@SimpleOrderBy`。
- 更新：`@Update`、增量更新、唯一更新。
- 删除：按查询对象删除，支持安全模式和逻辑删除。
- 统计：`@Count`、`@Sum`、`@Avg`、`@Min`、`@Max`、`@GroupBy`、`havingOp`。
- 多表：`@JoinOption`、链式 `join`、JPA `joinFetch`。
- JSON：注解式 `jsonPath`，以及链式 `jsonEq`、`jsonContains`、`jsonExists`、`jsonSelect`、`jsonValueSelect`、`jsonSet`、`jsonReplace`、`jsonArrayAppend` 等。数组通配路径的相等与多值查询见[JSON 数组包含查询](manual.md#151-json-数组包含查询)。
- 查询模式：默认 JPA/JPQL，可切换原生 SQL。
- 代码生成：实体驱动生成默认服务、控制器、请求对象和项目模板。

日常业务建议优先使用“DTO + 注解”的方式表达查询和更新；编程式链式 API 适合动态组合、临时扩展、后台任务、调试或注解不方便表达的少量场景。没有特殊原因时，查询模式保持默认 JPA/JPQL，不建议一开始就使用原生 SQL。

## 安装

通过 JitPack 使用：

```xml
<repositories>
    <repository>
        <id>jitpack.io</id>
        <url>https://www.jitpack.io</url>
    </repository>
</repositories>

<dependency>
    <groupId>com.github.Levin-Li.simple-dao</groupId>
    <artifactId>simple-dao-jpa-starter</artifactId>
    <version>6.0.0-SNAPSHOT</version>
</dependency>
```

如果直接使用本仓库构件：

```xml
<dependency>
    <groupId>com.levin.commons</groupId>
    <artifactId>simple-dao-jpa-starter</artifactId>
    <version>6.0.0-SNAPSHOT</version>
</dependency>
```

Spring 服务中注入：

```java
@Service
public class UserService {

    @Autowired
    JpaDao dao;
}
```

## 常见使用方式

### 唯一查询

```java
OrderInfo info = dao.findUnique(OrderInfo.class, req);
```

`findUnique` 表示“最多一条”：没有记录返回 `null`，超过一条抛异常。

查询完整实体后需要用 MapStruct 转为 `Info` 时，可以给当前 `SelectDao` 设置默认结果转换器：

```java
UserInfo info = dao.selectFrom(User.class)
        .eq(E_User.id, id)
        .setDefaultResultConverter(UserInfo.class, UserMapper.INSTANCE::toInfo)
        .findUnique();
```

列表、单条和分页查询的无参取数方式都会使用该转换器；显式查询登记的 `UserInfo.class` 时也会使用它。显式传入查询转换器时以显式转换器为准。指定列查询仍使用按结果类型的投影映射。

带条数限制的集合 `JOIN FETCH` 查询在最终 JPA 执行层自动先分页取得 ID，再抓取完整关联并恢复页内顺序，避免 Hibernate 内存分页。单值 fetch 和普通 JOIN 保持原执行路径；适用范围见 [用户手册](./manual.md)。

默认分页结果在已知总数时按页码和总数判断 `hasMore()`，末页恰好满页也会返回 `false`。未请求总数时仍按满页估算，详见[分页结果](manual.md#562-pagingdata)。

生成的实体 Mapper 只对 JPA 声明为延迟加载的属性检查实际加载状态，包括默认延迟加载的集合关联以及显式设置 `fetch = LAZY` 的关联或简单字段。已经加载的属性照常映射；尚未加载时 `Info` 中对应字段保持 `null`。关联实体存在可调用的 Mapper 时，由该 Mapper 转换其实体和 `Info`，并共享本次转换的延迟加载设置与循环引用上下文；缺少相应 Mapper 或方法时由 MapStruct 在当前 Mapper 中生成转换。需要允许转换时加载关联属性，可在当前 `SelectDao` 上调用 `setAllowLazyLoading(true)`。这个开关默认是 `false`；手写的转换器需自行决定如何读取关联属性。

生成的 Mapper 使用 `simple-dao-core` 的 `CycleAvoidingMappingContext` 和 `MapperJsonUtils`，不再生成模块内副本。每个 JPA 实体对应一个 Mapper；引用的非实体值对象由该 Mapper 复制。已知值类型的 List/Set 元素与 Map 键值按静态类型复制，`Map<String,Object>` 等未知值类型只新建 Map 容器、保留键值引用。声明为 JSON 字符串的字段使用完整泛型类型双向转换；`MapperJsonUtils.codec` 默认 Fastjson2，可替换为自定义 `JsonCodec`。

### 唯一更新

```java
dao.uniqueUpdateByQueryObj(req);
```

`uniqueUpdateByQueryObj` 表示“必须刚好更新一条”：0 条或多条都会抛异常。

### JSON 数组追加

```java
@Update(value = "roleList", incrementMode = true)
String role;
```

会生成类似 `json_array_append(...)` 的追加语义，适合角色、标签等数组字段。

编程式 API 也可以直接处理 JSON 查询、选择和更新：

```java
dao.selectFrom(User.class, "u")
        .jsonEq("profile", "$.level", "VIP")
        .jsonValueSelect("profile", "$.nickName", "nickName")
        .find(UserInfo.class);

dao.updateTo(User.class, "u")
        .jsonSet("profile", "$.level", "VIP")
        .jsonSet("profile", "$.enabled", true)
        .jsonRemove("profile", "$.temporary")
        .jsonArrayAppend("roleList", "R_MANAGER")
        .eq("id", userId)
        .limit(0, 1)
        .update();
```

同一列的多次 JSON 操作按调用顺序合成一次赋值，详见[多路径更新与空值](manual.md#json-多路径更新与空值)。

复杂且不通用的 JSON 表达式仍建议使用 `selectByStatement`、`where` 或 `setByStatement` 明确表达。

## JPA 查询和原生查询

默认使用 JPA/JPQL：

```java
dao.selectFrom(User.class, "u").find(User.class);
```

需要数据库原生能力时切换原生 SQL：

```java
dao.selectByNative(User.class, "u").find(User.class);
```

DTO 上也可以声明：

```java
@TargetOption(nativeQL = true, entityClass = User.class, alias = "u")
```

两种模式的差异见：[manual.md - 原生查询和 JPA 查询](./manual.md#71-原生查询和-jpa-查询)。

## 代码生成

普通字符串字段的 `@Contains` 会自动逐项处理关键词列表。按整体映射的 JSON 集合要逐个匹配候选值时，参见[什么时候使用 `@ForceSplitCondition`](manual.md#force-split-condition)。

对同时实现 `NamedObject` 和 `Identifiable`、名称与单一字符串或数字主键分开的实体，查询模板支持 `req.setContainsNameOrIdList(List.of("测试", "203"))`，名称或 ID 包含任一关键词即可匹配。详见[多关键词查询](manual.md#按名称或-id-搜索多个关键词)。

查询对象模板仅对 `java.time.LocalDate` 字段额外生成同名 `@Eq` 精确相等条件，并保留 `betweenXxx`、`gteXxx`、`lteXxx` 范围条件；其他日期／时间类型维持范围条件。

`simple-dao-codegen` 是 Maven 插件，可以基于实体生成默认服务、默认控制器、请求对象和项目模板。查询请求会同时生成自限定泛型的 `SimpleQuery<实体名>Req<T>` 与继承它的 `Query<实体名>Req`：前者承载通用排序和选择列，并保持链式调用的实际子类类型；后者补充实体字段条件。两者从实体专属 `XxxBaseRequest` 继承分组过滤字段。

插件配置示例：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">

    <!-- Auto gen by simple-dao-codegen, @time: ${.now}, 代码生成哈希校验码：[]，请不要修改和删除此行内容。 -->

    <modelVersion>4.0.0</modelVersion>

    <!-- 项目包名，将被作为模块的唯一标识  -->
    <groupId>com.levin.codegen.example</groupId>

    <artifactId>codegen-example</artifactId>
    <version>${revision}</version>

    <name>code-gen-example</name>
    <description>XX项目描述</description>

    <packaging>pom</packaging>

    <properties>
        <!-- 项目版本号-->
        <revision>1.0.0-SNAPSHOT</revision>

        <!-- Spring Boot 版本，请根据需要修改 -->
        <spring-boot.version>4.0.5</spring-boot.version>

        <levin.simple-dao.groupId>com.levin.commons</levin.simple-dao.groupId>
        <levin.simple-dao.version>6.0.0-SNAPSHOT</levin.simple-dao.version>

        <levin.service-support.groupId>com.levin.commons</levin.service-support.groupId>
        <levin.service-support.version>2.0.0-SNAPSHOT</levin.service-support.version>

        <!-- 跳过 install -->
        <maven.install.skip>true</maven.install.skip>
        <!-- 跳过 deploy -->
        <maven.deploy.skip>true</maven.deploy.skip>

    </properties>

    <repositories>
        <repository>
            <id>jitpack.io</id>
            <url>https://www.jitpack.io</url>
        </repository>
    </repositories>

    <pluginRepositories>
        <pluginRepository>
            <!--  插件库 -->
            <id>jitpack.io</id>
            <url>https://www.jitpack.io</url>
        </pluginRepository>
    </pluginRepositories>

    <build>
        <plugins>

            <plugin>
                <groupId>${levin.simple-dao.groupId}</groupId>
                <artifactId>simple-dao-codegen</artifactId>
                <version>${levin.simple-dao.version}</version>
                <configuration>
                    <!-- 生成的控制器代码是否包括目录-->
                    <isCreateControllerSubDir>true</isCreateControllerSubDir>

                    <!-- 是否生成BizController -->
                    <isCreateBizController>true</isCreateBizController>

                    <!-- 生成的DTO的Schema注解中描述的配置是否使用类引用-->
                    <isSchemaDescUseConstRef>true</isSchemaDescUseConstRef>

                    <!-- 集成 OakBaseFramework -->
                    <enableOakBaseFramework>false</enableOakBaseFramework>

                    <ignoreEntities></ignoreEntities>

                    <!-- 集成 DubboFramework -->
                    <enableDubbo>false</enableDubbo>

                </configuration>
                <dependencies>
                    <dependency>
                        <groupId>${levin.service-support.groupId}</groupId>
                        <artifactId>service-support</artifactId>
                        <version>${levin.service-support.version}</version>
                    </dependency>
                </dependencies>
            </plugin>

        </plugins>
    </build>

</project>
```

常用 goal：

| Goal | 作用 |
| --- | --- |
| `gen-demo-project-template` | 生成示例项目模板。 |
| `gen-code` | 扫描编译后的实体类，生成默认服务、默认控制器、请求对象等。 |
| `gen-project-entity-form-db` | 根据数据库表生成项目实体。 |
| `copy-template` | 拷贝模板资源，例如开发环境 docker-compose 模板。 |

实体变更后的标准顺序：

```bash
cd <实体模块目录>
mvn compile
mvn com.levin.commons:simple-dao-codegen:6.0.0-SNAPSHOT:gen-code
```

生成目录中如果存在 `code-gen.md`，表示该目录归生成器维护，不应手工修改。详细规则见：[manual.md - 代码生成工作流](./manual.md#17-代码生成工作流)。

## 项目结构

| 模块 | 说明 |
| --- | --- |
| `simple-dao-annotations` | DAO 注解定义。 |
| `simple-dao-core` | 核心 DAO API 和语句构建器。 |
| `simple-dao-jpa` | JPA/Hibernate 实现。 |
| `simple-dao-jpa-starter` | Spring Boot Starter。 |
| `simple-dao-code-gen` | Maven 插件和代码模板。 |
| `simple-dao-id-generator` | ID 生成支持。 |
| `simple-dao-examples` | 示例实体、DTO、Repository 和测试。 |
| `simple-dao-code-gen-example` | 代码生成示例项目。 |

## 开发命令

完整开发规则见：[项目开发规则](./docs/project-development-rules.md)。

```bash
# 编译全部模块
mvn compile

# 显式运行测试
mvn test -P '!01-跳过测试'

# DAO 行为或公共 API 变更后，必须运行综合示例测试
mvn -pl simple-dao-examples -am -Dtest=DaoExamplesTest -Dsurefire.failIfNoSpecifiedTests=false test -P '!01-跳过测试'

# 只运行示例模块及其依赖
mvn -pl simple-dao-examples -am test -P '!01-跳过测试'
```

`DaoExamplesTest` 是这个公共组件最重要的综合使用测试，覆盖大量真实注解、链式 API、Repository、JSON Path、统计等用法。凡是改动 DAO 行为、注解解析、查询/更新语句生成、JPA 实现、JSON 支持或公共 API，都要运行它；如果因为已有环境或生成代码问题无法通过，需要在提交说明或交付说明里明确写出失败原因。

## 文档

- 快速上手：[quickstart.md](./quickstart.md)
- 完整操作手册：[manual.md](./manual.md)
- 项目开发规则：[docs/project-development-rules.md](./docs/project-development-rules.md)
- 核心入口：[SimpleDao.java](./simple-dao-core/src/main/java/com/levin/commons/dao/SimpleDao.java)
- JPA 实现：[JpaDaoImpl.java](./simple-dao-jpa/src/main/java/com/levin/commons/dao/support/JpaDaoImpl.java)
- 代码生成插件：[CodeGeneratorMojo.java](./simple-dao-code-gen/src/main/java/com/levin/commons/dao/codegen/plugins/CodeGeneratorMojo.java)
- 综合示例测试：[DaoExamplesTest.java](./simple-dao-examples/src/test/java/com/levin/commons/dao/DaoExamplesTest.java)

## 联系方式

99668980@qq.com

## Hibernate 数据库结构安全校验

JPA 模块在 Spring Boot 配置加载完成后、创建容器前校验 `spring.jpa.hibernate.ddl-auto`，仅允许 `none` 或 `update`，未配置时默认 `none`。`create`、`create-drop`、`validate` 等其他值直接导致启动失败。原生 `hibernate.hbm2ddl.auto` 属性也会校验；Hibernate 接收最终属性时再次校验，JPA schema-generation 的数据库动作同样只允许 `none` 或 Hibernate 支持的 `update` 扩展，拒绝创建／删除动作。

同一早期校验还要求 `spring.jpa.open-in-view=false`，未配置时默认 `false`。显式启用或配置其他值时，在创建 Spring 容器之前抛出异常。

## 发布流程

默认仅对被修改的模块执行 `clean deploy`；发布失败后，再对整个项目执行 `clean deploy`。发布时不跳过测试，不自动修改版本号。具体步骤见 [发布流程](docs/release-workflow.md)。

JPA 安全配置的 `none`、`update`、`false` 白名单比较忽略大小写及前后空格；检查不修改原始配置值。

## API 数据属性权限元数据生成

实体上的 `RbacDataAttrGroup` 可规范化传递至创建、修改、查询和 Info 模型；配置样例、兼容边界及验证见[生成指南](simple-dao-code-gen/src/main/resources/RBAC数据属性分组生成指南.md)。运行时授权由 API 接入方执行。

### 应用级强制枚举记录范围

`MandatoryConditionProvider` 为结构化 DAO 统一提供枚举及受信字典标量的 DNF 范围；显式标记的 JSON 字符串列表还可使用“所有成员均获准”范围。它独立于普通业务条件与表达式上下文。接入、三态语义、更新新旧值校验、JPA 旁路限制与 JSON 方言边界见[完整手册](manual.md#受信的枚举记录范围mandatorycondition)。

### 实体专属请求父类

代码生成器每轮生成 `XxxBaseRequest<T>`，放在 commons 请求基类与实体的查询、更新、删除、ID 请求之间；创建请求维持直接继承原 commons 基类。继承链见[手册](manual.md#实体专属请求父类)。

### 运行时 DAO 逻辑组

在任意请求对象的类或字段上用 `@DaoLogicGroup` 定义组，再用 `@Eq(group = "名称")`、`@In(group = "名称")` 等条件注解加入组。指定 `group` 的条件独立进入目标组，不受字段所在 `AND` / `OR` 节点控制，条件自身及目标组的 `condition` 仍然生效。`condition` 控制整个组是否启用；组启用后，成立的直接子元素少于 `minConditions` 时使用 `unless`，未配置则报错。`parent` 可建立子组。完整示例和计数规则见[运行时 DAO 逻辑组](manual.md#运行时-dao-逻辑组)。

### 实体字段逻辑分组生成

`@DaoLogicGroup` 在请求对象类或字段上唯一地定义一个组；`@Eq(group = "...")`、`@In(group = "...")` 等 WHERE 条件注解引用该组。运行时不要求请求对象继承特定基类。生成器默认把实体类上的组定义和带 `group` 的过滤字段生成到 `XxxBaseRequest`，供继承它的请求对象使用；过滤字段以比较操作符为前缀，例如 `eqSalesUserId`、`inSalesOrgIdList`，条件注解的 `value` 使用 `E_实体.字段` 常量。标量 `@Id` 可作为过滤字段，复合主键不可用。`@GenDaoLogicGroup` 的 `injectOverride`、`injectRequired` 分别传给生成字段上 `@InjectVar` 的 `isOverride`、`isRequired`，默认分别为 `"true"` 和 `"false"`。`parent` 默认为空，表示顶层组；非空时指向父组，生成和运行时都检查缺失、自引用与循环。用法见[手册](manual.md#实体字段逻辑分组生成)。

严格表达式作用域：[使用指南](docs/严格表达式求值作用域.md)。

[公开、共享与私有设置指南](simple-dao-code-gen/src/main/resources/公开共享与私有设置指南.md)。
