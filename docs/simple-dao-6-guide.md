# Simple DAO 6.0 用户手册

> **设计预览，尚未发布。** 本页用示例约定 6.0 的用法。当前 4.x 项目请使用[快速接入](../quickstart.md)和[现行手册](../manual.md)。尤其不要把 6.0 的裸 `@OR` 直接复制到 4.x，它在旧版会影响后续字段。

## 按需求找写法

| 我想做什么 | 从哪里开始 |
|---|---|
| 一个搜索框匹配名称或编码，另加启用状态 | [先跑通一个列表查询](#列表查询) |
| 给不同输入框的条件加一对括号 | [跨字段组合](#跨字段组合) |
| 制作、销售分别匹配，防止组织和人员串组 | [组织和人员配对](#组织和人员配对) |
| 一个输入既参加本地 OR，又独立参加另一个组 | [一个字段加入多个组](#一个字段加入多个组) |
| Java 代码临时追加条件 | [嵌套对象与回调](#嵌套对象与回调) |
| 现有请求不够用，想复用附加 DTO 或一段 Java 条件 | [扩展基础查询](#基础查询不够用时) |
| 选择多种查询注解，检查列表查询效率 | [条件速查](#常见查询先选注解)和[查询优化](#查询慢时先检查什么) |
| 新增记录、带条件修改和删除，失败一起回滚 | [声明式与编程式事务](#多次读写一起提交) |
| 用同一个值比对旧数据并更新 JSON | [按条件更新](#按条件更新) |
| 忽略大小写、分段显示或转换比较值 | [字段与参数表达式](#字段与参数表达式) |
| 临时传入金额门槛，在结果对象上读取请求参数 | [本次查询传变量](#本次查询传变量) |
| 查看固定变量名、同名优先级和缺值规则 | [变量速查](#变量速查) |
| 查一页、改一条、限制批量更新或删除的范围 | [安全查询与写入](#安全查询与写入) |
| 一次查询统计总单数和达标金额 | [条件报表](#条件报表) |
| 排查条件消失、多查或少查 | [规则速查](#规则速查)和[常见问题](#常见问题) |
| 从 4.4 迁移 | [迁移对照](#迁移对照) |

**先记住一条规则。** 普通条件默认用 AND 连接。只给同一个输入的多个条件加括号，就把 `@OR` 写在字段上。要把不同输入合起来，就在类上定义组，在每个条件上写 `group`。组内还需要分组时才用 `parent`。

## 列表查询

**U1 · 需求**  用户输入 blue，同时勾选“仅启用”。名称或编码中有 blue 就匹配，但停用的记录不显示。

假设服务中已注入 `SimpleDao dao`，实体 `Material` 有 `id`、`name`、`code`、`enabled` 等属性。示例使用 Java 17，省略包声明和访问器。查询字段用实体属性名。注解来自 Simple DAO，逻辑注解使用大写的 `@OR`、`@AND`。

```java
class SearchReq {
    @OR
    @Contains("name") @Contains("code")
    String keyword;

    @Eq Boolean enabled;
}
```

在服务方法中给请求赋值，然后查询第一页。

```java
SearchReq req = new SearchReq();
req.keyword = "blue";
req.enabled = true;

SimplePaging paging = new SimplePaging()
        .setPageIndex(1).setPageSize(2).setRequireTotals(true);
PagingData<Material> page = dao.selectFrom(Material.class, "m")
        .appendByQueryObj(req)
        .orderByAsc("id")
        .findPaging(Material.class, paging);
```

等价条件为 `(name LIKE '%blue%' OR code LIKE '%blue%') AND enabled = true`。把 enabled 移到第一行不会改变结果。keyword 为空时忽略整个搜索框，enabled 仍有效。

### 示例数据

下表供 U1 到 U4 共用。假定当前用户在租户 T1，系统已应用可信租户范围。每例独立查询，按 id 升序。制作和销售两列都按“组织 / 人员”展示，横线表示 NULL。

| id | 租户 | 启用 | 名称 | 编码 | 制作 | 销售 | 创建人 |
|---:|---|---|---|---|---|---|---|
| 1 | T1 | 是 | blue | x | A / U | B / V | V |
| 2 | T1 | 是 | x | blue-2 | B / V | A / U | V |
| 3 | T1 | 是 | x | x | A / V | B / U | V |
| 4 | T1 | 是 | blue | x | B / V | B / V | U |
| 5 | T1 | 否 | blue | x | A / U | B / V | V |
| 6 | T1 | 是 | x | blue-6 | A / V | B / V | V |
| 7 | T2 | 是 | blue | x | A / U | A / U | U |
| 8 | T1 | 是 | — | — | — | — | — |

第一页的 `page.getItems()` 是 1、2，`page.getTotals()` 为 4，`page.hasMore()` 为 true。第二页是 4、6，已满页但没有下一页。清空关键词后总数为 6。如果只要列表，用 `.find(Material.class)` 替换 `.findPaging(...)`。

## 跨字段组合

用户分别填写名称和编码，任意一项匹配即可，启用状态必须单独满足。

```java
@OR(name = "search")
class TwoInputs {
    @Contains(value = "name", group = "search") String name;
    @Eq Boolean enabled;
    @Eq(value = "code", group = "search") String code;
}
```

沿用 U1 的查询调用，把 req 换成 TwoInputs。传入 name 为 blue、code 为 blue-2、enabled 为 true，命中 1、2、4。第 6 行编码是 blue-6，精确匹配失败。只填写编码时命中 2。两个输入均为空时，仅保留启用状态和租户范围。

## 组织和人员配对

**U2 · 需求**  可以查看自己创建的物料，也可以查看制作或销售环节中组织和人员同时匹配的物料。使用三个组，外层 visible 表示任一分支命中即可，内层两个 AND 组各自要求组织和人员齐全。

```java
@OR(name = "visible", minConditions = 1, unless = "1=2")
@AND(name = "production", parent = "visible", minConditions = 2, unless = "1=2")
@AND(name = "sales", parent = "visible", minConditions = 2, unless = "1=2")
class MaterialScope {
    @In(value = "prodOrg", group = "production")
    @In(value = "salesOrg", group = "sales")
    List<String> orgIds;

    @Eq(value = "prodUser", group = "production")
    @Eq(value = "salesUser", group = "sales")
    @Eq(value = "creator", group = "visible")
    String userId;
}
class MaterialQuery extends MaterialScope {
    @Eq Boolean enabled;
}
```

在服务端新建请求，从当前身份读取组织和人员。下面用固定示例值代替身份读取。实际接口不要让客户端填写这些范围字段。

```java
MaterialQuery req = new MaterialQuery();
req.orgIds = List.of("A");
req.userId = "U";
req.enabled = true;
List<Material> rows = dao.selectFrom(Material.class, "m")
        .appendByQueryObj(req).orderByAsc("id").find(Material.class);
```

结果为 1、2、4。第 3 行的制作组织和销售人员分别匹配，不能跨组配对。第 5 行虽然制作组匹配，仍被 enabled 排除。第 7 行属于其他租户，即使三个分支都命中，也会被外层租户条件排除。

```sql
WHERE tenant = :tenant AND enabled = :enabled
  AND ((prod_org IN (:org) AND prod_user = :uid)
    OR (sales_org IN (:org) AND sales_user = :uid)
    OR creator = :uid)
```

如果只拿到人员 U，两个配对组均由 `1=2` 替代，创建人分支仍可匹配第 4 行。若只拿到组织 A，人员条件缺失，结果为空。不要把组织和人员分别展开成两个大 OR，否则第 3 行也会误入结果。

## 一个字段加入多个组

**U3 · 需求**  同一个 userId 既能搜索参与人，也能判断创建人。关闭参与人搜索时，创建人条件仍需生效。

```java
@AND(name = "match")
@OR(name = "visible", minConditions = 1, unless = "1=2")
class MixedReq {
    @OR(group = "match", condition = "#searchParticipants")
    @Eq("prodUser") @Eq("salesUser")
    @Eq(value = "creator", group = "visible")
    String userId;

    @In(value = "prodOrg", group = "visible") List<String> orgIds;
    @Ignore boolean searchParticipants;
    @Eq Boolean enabled;
}
```

输入 U、[A]、true、true 时，条件为 `(prodUser=U OR salesUser=U) AND (creator=U OR prodOrg IN [A]) AND enabled`，得到 1、3。仅关闭 searchParticipants 后得到 1、3、4、6。creator 不随局部 OR 消失。

## 嵌套对象与回调

**U4 · 需求**  前端已提交一个 contact 对象，里面两个条件任意命中即可。字段本身就能给子对象加括号。

```java
class Contact {
    @Eq("prodUser") String production;
    @Eq("salesUser") String sales;
}
class Filter {
    @OR Contact contact;
    @Eq Boolean enabled;
}
```

contact 两个字段均为 U、enabled 为 true，得到 1、2、3。等价的 Lambda 如下。混合方式可由 DTO 提供 enabled，由回调补充参与人 OR。

```java
dao.query(Material.class)
    .eq(Material::getEnabled, true)
    .or(g -> g.eq(Material::getProdUser, "U")
              .eq(Material::getSalesUser, "U"))
    .list();
```

如果业务方法偶尔需要加一个条件，可以把注解和 Java 条件混用。这里 req 是 U1 的 SearchReq，keyword 为 blue，enabled 为 true。额外限制 id 大于 2，结果为 4、6。

```java
dao.query(Material.class)
    .apply(req)
    .gt(Material::getId, 2L)
    .list();
```

普通追加条件与已有条件默认相与。要把额外条件放进已有的 OR，可用 `group("search", g -> g.eq(Material::getId, 6L))` 追加到明确开放的 search 组。组定义缺失时会报错。权限策略由服务端管理。

## 基础查询不够用时

**U10 · 一个物料列表，三个页面共用。** 普通页面只搜关键词。制作页面再按组织和编号范围筛选。待办页面还要根据当前用户判断参与关系。沿用[示例数据](#示例数据)，结果集按 id 列举，租户范围由服务端提供。

| 需求发生在哪儿 | 优先选什么 | 原因 |
|---|---|---|
| 每个页面都有的筛选 | 基础请求上的注解 | 看字段就知道如何查询 |
| 只有一类页面需要，经常复用 | 再传一个注解条件对象 | 不改基础请求，不复制原有字段 |
| 每次条件相同，只有值或开关不同 | `withCtxVar` 或 `@CtxVar` | 只提供值，保持条件结构稳定 |
| 运行时才知道有几组条件、怎样组合 | Java 回调 | 可以循环、分支、复用一段条件 |
| 现有操作符无法表达的数据库能力 | 封装带参数的 HQL 或 SQL 片段 | 将方言差异留在一个可测试的地方 |
| 要让多次读写一起提交或回滚 | [事务](#多次读写一起提交) | 事务包围整个业务动作 |

### 第一步，写基础请求

```java
@TargetOption(entityClass = Material.class, alias = "m")
class MaterialSearch {
    @OR
    @Contains("name") @Contains("code")
    String keyword;

    @Eq Boolean enabled;
}

MaterialSearch base = new MaterialSearch();
base.keyword = "blue";
base.enabled = true;
List<Material> rows = dao.findByQueryObj(Material.class, base);
```

命中集合为 1、2、4、6。上面只展示过滤，未显式指定排序的列表不保证返回顺序。只做普通查询，读到这里就可以开始用。

### 第二步，传入附加条件对象

```java
class ProductionFilter {
    @In("prodOrg") List<String> organizations;
    @Gte("id") Long firstId;
    @Lt("id") Long endExclusive;
}

ProductionFilter extra = new ProductionFilter();
extra.organizations = List.of("A");
extra.firstId = 2L;
extra.endExclusive = 7L;

List<Material> rows = dao.findByQueryObj(Material.class, base, extra);
```

条件相当于 `(名称或编码包含 blue) AND 启用 AND 制作组织属于 A AND id >= 2 AND id < 7`，只命中 6。去掉 extra 后仍能得到原来的四条。这里的组织是业务筛选，不能代替权限范围。

- 复用现有生成服务时，保留 `service.query(base, paging, extra)` 和 `service.count(base, extra)` 这类入口。base 需是该服务声明的请求类型，附加对象走 queryObjs 参数。只接收列名的重载不接收条件对象。
- 基础 DTO 不能修改时，把差异放进 extra。只有接口确实需要一个扁平请求类型时，才考虑继承基础请求。嵌套 DTO 则适合请求本来就有子对象的场景。
- 主对象确定查询目标。附加对象可以增加条件，不得静默改写主实体、别名、结果类型或分页。两个对象同时约束同一属性时取交集，后面的条件不会覆盖前面的条件。

### 第三步，按需追加 Java 条件

页面传来多对“制作组织和人员”，必须逐对匹配。两对输入 (A,U)、(B,V) 表达为 `(prodOrg=A AND prodUser=U) OR (prodOrg=B AND prodUser=V)`。不能拆成两个独立 IN，那会把 (A,V) 也算进去。

```java
record Pair(String org, String user) {}

Consumer<SelectDao<Material>> assignedTo(List<Pair> pairs) {
    if (pairs == null || pairs.isEmpty()) {
        throw new IllegalArgumentException("至少选择一个组织和人员组合");
    }
    List<Pair> selected = List.copyOf(pairs);
    for (Pair pair : selected) {
        if (pair.org() == null || pair.org().isBlank()
                || pair.user() == null || pair.user().isBlank()) {
            throw new IllegalArgumentException("组织和人员须成对填写");
        }
    }
    return q -> q.or(any -> {
        for (Pair pair : selected) {
            any.and(both -> both.eq(Material::getProdOrg, pair.org())
                                 .eq(Material::getProdUser, pair.user()));
        }
    });
}
```

下面保留 4.x 的 Consumer 参数传递方式，作用域式 `or(...)` 和 `and(...)` 为 6.0 拟议语法。可复用的是条件定义，每次查询分别创建构建器。

```java
var pairs = List.of(new Pair("A", "U"), new Pair("B", "V"));
Consumer<SelectDao<Material>> match = assignedTo(pairs);
Consumer<SelectDao<Material>> order = q -> q.orderByAsc(Material::getId);
var paging = new SimplePaging().setPageIndex(1).setPageSize(2).setRequireTotals(true);

PagingData<Material> page = dao.findPagingDataByQueryObj(
        Material.class, base, paging, match, order);
```

命中 1、2、4，第一页是 1、2，总数 3。第 6 行是 (A,V)，必须排除。再把上一步的 extra 放到 match 前面，结果为空。扩展不需要先查出列表再在 Java 中筛选。

### 追加到根条件，还是加入已有 OR

沿用[跨字段组合](#跨字段组合)的 TwoInputs，name 为 blue、code 为 blue-2、enabled 为 true。假设另有一条规则要匹配 id 为 6 的物料。

| 调用 | 逻辑 | 命中 ID |
|---|---|---|
| 不扩展 | 启用 AND (名称匹配 OR 编码匹配) | 1、2、4 |
| `.eq(Material::getId, 6L)` | 启用 AND (名称匹配 OR 编码匹配) AND id=6 | 空 |
| `.group("search", g -> g.eq(Material::getId, 6L))` | 启用 AND (名称匹配 OR 编码匹配 OR id=6) | 1、2、4、6 |

只有明确开放的业务组允许追加。查询对象上的局部 OR 只包住当前字段，外部不能靠紧邻字段或回调顺序加入它。找不到组、组不开放、查询对象与扩展的目标类型不一致时，在发出 SQL 前报告错误。

### 常见查询先选注解

| 想查什么 | 示例 | 注意事项 |
|---|---|---|
| 精确值和多选 | `@Eq String status`、`@In("status") List<String> states` | 同时提供时是交集 |
| 起止日期任一可空 | `@Gte("createdAt") LocalDateTime start`、`@Lt("createdAt") LocalDateTime end` | 用下个周期零点作为右边界，避免漏掉小数秒 |
| 包含和前缀 | `@Contains("name")`、`@StartsWith("code")` | 编码前缀能满足时优先选前缀，索引效果看执行计划 |
| 未分配负责人 | `@IsNull(value = "ownerId", condition = "#_fieldVal == true") Boolean unassigned` | false 时不加条件 |
| JSON 属性或数组成员 | `@Eq(value = "profile", jsonPath = "$.city")`、`@Eq(value = "tags", jsonPath = "$[*]")` | 数组成员精确匹配与文本包含不同 |
| 多表同名字段 | `@Eq(value = "id", domain = "customer")` | 先声明关联与别名，domain 本身不会创建 JOIN |
| 只取列表需要的列 | 结果 DTO 上的 `@Select("id")`、`@Select("name")` | 筛选放在请求上，结果 DTO 决定投影 |

### 查询慢时先检查什么

1. **是否真的要总数。** 只看下一页可以关闭 requireTotals，满页时 hasMore 只是估算。只要统计则关闭 requireResultList。需要准确判断满页末尾时保留总数。
2. **是否取回了不显示的列或关联。** 列表只展示编号和名称就声明这两列。需要关联时明确抓取范围。集合抓取分页先查 ID，再加载当前页的关联，避免逐行查询。
3. **条件是否在数据库分页前生效。** 先加基础请求、附加 DTO 和回调，再执行分页。列表与 COUNT 使用同一份过滤条件，分页只构建一次，回调不要发送消息、写库或调用终结方法。
4. **排序是否稳定。** 业务排序列可能重复时追加主键。比较查询计划、实际 SQL 条数、返回行和耗时，再决定是否增加索引。大导出优先按稳定键分批读取。

### 还有哪些查询值得简化

下面是待评审的新增能力，方法名尚未确定。它们应当能直接复用上面的 base、extra 和 match。

| 业务问题 | 建议入口 | 希望省掉的工作 |
|---|---|---|
| 是否存在匹配的物料 | `exists()` | 只取是否命中，不为判断存在加载实体或统计全部记录 |
| 无限滚动是否还有下一页 | `slice(pageSize)` | 取至多一条额外记录判断下一页，返回前去掉它，免查总数 |
| 时间相同的记录如何稳定翻页 | `seekAfter(cursor, pageSize)` | 用业务排序键和唯一主键定位下一页，避免深分页跳过大量记录 |
| 为什么某个查询条件没生效 | `explain()` | 本地显示条件来源、所属组、跳过原因和参数类型，默认不显示值，不执行数据库查询 |

优先评审 exists 和 slice。列表若因关联查询发生去重，slice 必须在与列表相同的分页单位上判断下一页。游标须匹配当前筛选、排序和数据范围，不能替代每次请求的授权校验。

## 按条件更新

**U5 · 需求**  只把历史昵称匹配的记录更新到指定昵称。

```java
class RenameReq {
    @Update(value = "profile", jsonPath = "$.nickname")
    @Eq(value = "history", jsonPath = "$.oldNickname")
    String nickname;
}
```

假设 Customer 实体有 profile、history 两个 JSON 对象。输入 Ana，且限定客户主键，只有该客户的 history.oldNickname 为 Ana 且属于可信范围时才更新 profile.nickname，保留 profile 的其他键。

```java
RenameReq patch = new RenameReq();
patch.nickname = "Ana";
int changed = dao.updateTo(Customer.class)
        .appendByQueryObj(patch)
        .eq("id", customerId)
        .update();
```

如果希望旧昵称和新昵称不同，拆成两个输入字段，分别标注 `@Eq` 和 `@Update`。同一个输入字段上的两个操作默认读取同一个值。

## 字段与参数表达式

**U6 · 查询时忽略首尾空格和大小写。** 假设数据库里是 `ana`，用户输入 `" Ana "`。先写普通的 `@Eq("name")`，它比较的是 `u.name = ?`。要在等号两边都做同样的处理，可以把函数包在原来那一侧的表达式外面。

```java
import com.levin.commons.dao.annotation.C;

@Eq(value = "name",
    fieldExpr = "LOWER(TRIM(" + C.ORIGIN_EXPR + "))",
    paramExpr = "LOWER(TRIM(" + C.ORIGIN_EXPR + "))")
String name;
```

生成的条件是 `LOWER(TRIM(u.name)) = LOWER(TRIM(?))`，绑定值仍为 `" Ana "`。比较时两边都变成 `ana`。

**读到 `C.ORIGIN_EXPR` 时，把它读作“这里放回原来的表达式”。** 旧代码中的 `$$` 就是这个常量的值。推荐引用常量，不必记符号。它不会读取名为 name 的变量，也不会把输入文本直接拼进 SQL。

| 放在哪里 | 代入什么 | 例子 |
|---|---|---|
| fieldExpr、fieldCases | 当前步骤之前的字段表达式 | 已加别名的列、JSON 提取结果或上一步 CASE |
| paramExpr、paramCases | 当前步骤之前的参数表达式 | 通常是绑定占位符 `?`，也可以是上一步 CASE |

**按分数分级和会员身份调整阈值。** 下面两个字段分别独立使用。

```java
@Select(value = "score", fieldCases = @Case(value = {
    @Case.Branch(when = C.ORIGIN_EXPR + " >= 90", then = "'优秀'"),
    @Case.Branch(when = C.ORIGIN_EXPR + " >= 60", then = "'及格'")
}, elseExpr = "'不及格'"))
String level;

@Gt(value = "amount", paramCases = @Case(
    value = @Case.Branch(when = "o.vip = true", then = C.ORIGIN_EXPR + " * 0.8"),
    elseExpr = C.ORIGIN_EXPR))
BigDecimal threshold;
```

90 分显示优秀，60 分显示及格。CASE 按书写顺序取第一个命中分支。金额输入 100 时，生成 `o.amount > CASE WHEN o.vip = true THEN ? * 0.8 ELSE ? END`，两个位置均绑定 100。会员门槛为 80，其他人是 100。

## 条件报表

**U7 · 需求**  按组织展示全部订单数，同时统计达标金额。先排除已删除订单，再从剩余订单中选出已支付订单，以及金额超过阈值的已完成订单。这个判断只用于达标金额，所有行都参与总单数。

先用一段熟悉的条件表达式。只想新增一个指标时，加一个字段即可。

```java
@TargetOption(entityClass = Order.class, alias = "o")
class OrderReport {
    @Ignore BigDecimal minAmount;
    @GroupBy("org") String org;
    @Count Long total;
    @Sum(value = "amount", whenExpr = """
        o.deleted = false AND (
            o.status = 'PAID' OR
            (o.status = 'DONE' AND o.amount > :minAmount)
        )
        """)
    BigDecimal qualifiedAmount;
}

OrderReport report = new OrderReport();
report.minAmount = new BigDecimal("100");
List<OrderReport> rows = dao.findByQueryObj(OrderReport.class, report);
```

| 组织 | 输入订单 | total | qualifiedAmount |
|---|---|---:|---:|
| A | PAID 20、DONE 120、DONE 80、已删除 PAID 40 | 4 | 140 |
| B | DONE 100、VOID 50 | 2 | 0 |
| C | PAID 空金额、PAID 30 | 2 | 30 |

第 B 组仍然显示，因为 `whenExpr` 只影响这个金额指标。若把条件放到 WHERE，第 B 组会消失，A 的总单数也会变成 2。条件 COUNT 只统计命中行，指定列时再排除空值。AVG、MIN、MAX 忽略未命中行，整组未命中时返回 NULL。

希望把比较符、固定值和变量分开声明时，可把上面的 Sum 换成下面的写法。两种写法任选一种。

```java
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
```

单条件可简写为 `@Count(when = @When(@C(value = "status", param = "PAID")))`。多个平铺的 C 默认相与。结构化条件支持 And → Or2 → And3 和 Or → And2 → Or3。超过三层时使用 whenExpr。大写 AND、OR 给请求条件分组，大小写混合的 And、Or 只在指标内部使用。

## 本次查询传变量

**U8 · 同一张订单报表，财务看 100 元以上的订单，运营看 500 元以上的订单。** 门槛只对本次调用有效。把它交给当前查询，DTO 就不必为每种报表增加字段。

方法名中的 `Ctx` 是 Context（上下文）的缩写。`withCtxVar("showAmount", true)` 把开关放入本次 DAO 操作的上下文，注解通过 `#showAmount` 读取它。

以下 `withCtxVar`、`DaoVars`、`#_query` 和同名处理是 6.0 建议写法。4.4 已有 `setContext`、`@CtxVar` 和内置字段变量，详见[旧手册第六章](../manual.md#6-动态变量与上下文变量)。

```java
class ReportVars {
    static final String MIN = "minAmount";
    static final String SHOW = "showAmount";
}

class OrderMetrics {
    @Count Long total;

    @Sum(value = "amount",
         condition = "#" + ReportVars.SHOW + " == true",
         whenExpr = "o.amount >= :" + ReportVars.MIN)
    BigDecimal largeAmount;
}

List<OrderMetrics> rows = dao.selectFrom(Order.class, "o")
        .withCtxVar(ReportVars.MIN, new BigDecimal("100"))
        .withCtxVar(ReportVars.SHOW, true)
        .find(OrderMetrics.class);
```

同一范围内有三笔订单，金额分别为 80、120、600。门槛 100 时返回总数 3、金额 720。另建查询传 500 时返回总数 3、金额 600。开关为 false 时只查询总数，未选择的金额字段保持 null，毋须提供门槛。开关为 true 却没有门槛时，应提示 `OrderMetrics.largeAmount 缺少变量 minAmount`。

多个值也可以一次传入。建议保留原有 `setContext` 作为批量入口，单个 `withCtxVar` 只增补或替换一个键。先设置上下文，再追加请求、选择结果类型并执行。

```java
dao.selectFrom(Order.class, "o")
    .setContext(Map.of(ReportVars.MIN, new BigDecimal("500"), ReportVars.SHOW, true))
    .find(OrderMetrics.class);
```

### 调用方已有请求对象

同一 DTO 上判断其他属性，直接写 `condition = "#showAmount == true"`。切换到结果 DTO 后，建议用固定的 `#_query` 读主请求。想让多个结果类型共用一个变量，或需要改名、计算、按条件导出时，沿用 `@CtxVar`。

```java
class ReportReq {
    @Ignore @CtxVar(varName = ReportVars.MIN)
    public BigDecimal threshold;

    @Ignore
    public boolean showAmount;
}

class ReportRow {
    @Count Long total;
    @Sum(value = "amount",
         condition = "#_query.showAmount",
         whenExpr = "o.amount >= :minAmount")
    BigDecimal largeAmount;
}

ReportReq req = new ReportReq();
req.threshold = new BigDecimal("100");
req.showAmount = true;
List<ReportRow> rows = dao.selectFrom(Order.class, "o")
        .appendByQueryObj(req)
        .find(ReportRow.class);
```

这里 `@Ignore` 让控制值不自动生成 WHERE。请求的 threshold 通过 `@CtxVar` 导出为 minAmount，结果对象直接用 `:minAmount`。需要临时改门槛时，在这次调用中加 `.withCtxVar(ReportVars.MIN, new BigDecimal("500"))`，原请求仍为 100。若改用结构化条件，对应写法为 `@C(value = "amount", op = Op.Gte, paramRef = ReportVars.MIN)`。

### 注入字段和导出变量

| 需求 | 写法 | 值流向 |
|---|---|---|
| 服务端给查询提供当前用户 | `@InjectVar("_currentUserId") @Eq("creatorId") String creator;` | 已配置的注入来源 → 请求字段 → 比较参数 |
| 请求里的日期给多个结果指标使用 | `@Ignore @CtxVar LocalDateTime weekBegin;` | 请求字段或 getter → 本次 DAO 上下文 |
| 只导出有值的关键词 | `@CtxVar(varName = "term", condition = "#isNotEmpty(#_fieldVal)")` | 当前字段 → 命名变量 term |
| 根据两个开关计算一个开关 | `@CtxVar(varName = "showExtra", value = "#showName == true or #showCode == true")` | 计算结果 → 命名变量 showExtra |
| 服务方法临时传入阈值 | `.withCtxVar("minAmount", min)` | 调用方 → 本次 DAO 上下文，不写回 DTO |

单独写 `@InjectVar` 不会自动提供用户身份。应用需提供可信注入来源。操作必须依赖该值时，再声明必填和相应的数据范围策略。组织、用户、租户等可信值不能靠普通请求变量证明。

## 变量速查

**先看变量在哪儿用。** 判断“是否生成”用 SpEL，给数据库传值用绑定参数，引用被包裹的列或参数用 `C.ORIGIN_EXPR`。

| 写法 | 用途 |
|---|---|
| `#showAmount`、`#_query.showAmount` | 在 condition 中读开关或主请求属性 |
| `:minAmount` | 在 HQL / SQL 条件中绑定命名参数，优先使用 |
| `${:weekBegin}` | 保留旧版 DAO 的参数占位写法，同样按值绑定 |
| `paramRef = "minAmount"` | 结构化条件直接引用变量名，不加前缀 |
| `C.ORIGIN_EXPR` | 把当前步骤的输入表达式放回函数或 CASE 中 |
| `E_Order.amount`、`E_Order.F_amount` | 普通属性常量、带字段转换标记的常量。保留旧版 F$: 和 E$: 标记 |
| `C.FIELD_VALUE`、`C.BLANK_VALUE` | 动态选择已允许的列、显式取消默认别名 |
| `domain = "#!spel: #tableAlias"` | 从本次查询已经声明的别名中选择 |
| `${name}` | 旧版直接替换语句文本，仅用于服务端固定片段。金额、时间、ID 等始终按值绑定 |

### 哪些名字是固定的

建议用 `DaoVars` 提供下列编译期字符串常量，常量值不含 SpEL 的井号。例如 `condition = "#" + DaoVars.QUERY + ".showAmount"` 等价于 `condition = "#_query.showAmount"`。常量名为设计提案。

| 变量 | 建议常量 | 使用时如何理解 |
|---|---|---|
| `_query` | `DaoVars.QUERY` | 本次主请求对象，进入嵌套 DTO 或结果模型时仍指向它 |
| `_this` | `DaoVars.THIS` | 当前解析的对象。只有结果类型而没有实例时不假造对象 |
| `_fieldName` / `_name` | `DaoVars.FIELD_NAME` | 当前 DTO 属性名，保留旧简称 |
| `_fieldVal` / `_val` | `DaoVars.FIELD_VALUE` | 当前输入值，和用于选择动态列的 `C.FIELD_VALUE` 不同 |
| `_isQuery` / `_isSelect` | `DaoVars.IS_QUERY` | 当前操作为查询，包括分页列表和总数 |
| `_isUpdate`、`_isDelete` | `DaoVars.IS_UPDATE`、`DaoVars.IS_DELETE` | 标识当前写入动作 |
| `C.VALUE_EMPTY`、`C.VALUE_NOT_EMPTY` | 沿用已有常量 | 判断当前值是否为空。其他值可用 `#isEmpty(...)` 和 `#isNotEmpty(...)` |

主请求默认取第一个顶层业务请求实例，跳过分页对象、Map、回调、实体类型和结果类型。后续附加对象不会替换主请求。没有主请求时不能解引用它。需要引用附加对象的值时，显式使用 `@CtxVar` 导出。

### 同名变量怎么选

以下是 6.0 建议规则，方便调用方预测最终取值。

1. 框架保留名、内置函数和可信范围由框架管理。试图用普通参数改写这些值应报错。
2. 普通业务变量先取本次显式传值，再取 `@CtxVar` 导出值，再取当前 DTO 同名属性，最后取线程与全局默认值。要准确读取原字段，明确写 `#_query.threshold` 或 `#_this.threshold`。普通 DTO 的隐式字段绑定仍取该字段，不因同名变量改变。
3. 对同一个键重复调用 `withCtxVar` 时，使用最后一次显式值。两个不同来源的注解同名导出时报冲突，不能靠字段排列决定。旧版 `forceOverride` 的默认覆盖行为需在迁移时逐项检查。
4. 已显式提供 null 不继续回退。启用的必需比较值缺失或为 null 时报告变量名和使用位置。可选比较通过 condition 明确跳过，判断数据库空值用 IsNull。缺失的可选开关用 `#showAmount == true`，未提供时不启用。
5. 本次操作的列表、COUNT、预检查和实际写入共用同一份已绑定值。子查询可读取外层显式传值，自己的变量不回写外层。新建构建器后不继承上次临时值。
6. 旧版线程上下文适合请求级公共值，全局上下文只放稳定配置。保留[严格作用域](严格表达式求值作用域.md)，启用后排除线程、全局和 Bean 解析，保留显式传值、请求对象、允许的导出及内置函数。权限判断始终使用可信策略。

## 安全查询与写入

**U9 · 先选业务动作。** 普通列表给出页大小。修改或删除时，先说清要处理哪些记录，再说明允许影响几条。普通调用沿用安全默认值。下面是 6.0 的建议行为，示例中的 20、100 是本次业务选择的上限。

| 用户意图 | 建议入口 | 没有匹配记录 | 超过预期 |
|---|---|---|---|
| 看一页 | `findPaging(..., paging)` | 空列表 | 在允许的页大小内分页，超过服务端上限报错 |
| 只查数量 | `count()` | 0 | 不加载明细，仍应用相同数据范围 |
| 查一条，允许不存在 | `findUnique()` | null | 多条报错 |
| 可以改不到，最多一条 | `singleUpdateByQueryObj(req)` | false | 多条报错并回滚 |
| 必须改到一条 | `uniqueUpdateByQueryObj(req)` | 报错 | 多条报错并回滚 |
| 删除一条 | `singleDeleteByQueryObj` 或 `uniqueDeleteByQueryObj` | 分别为 false 或报错 | 多条报错并回滚 |
| 一批最多改 100 条 | `maxAffected(100)`，拟新增 | 0 | 整批拒绝或回滚，不截取前 100 条 |

### 没填搜索词，能不能查

可以。U1 中启用条件和关键词都为空时，仍允许在本租户内按页浏览。分页大小必须为正且不超过服务端配置。未指定大小时采用服务端有界默认值。旧版负数表示无限制的用法不建议在 6.0 普通入口继续使用。大批量导出采用稳定排序、分批读取，每批都应用同一数据范围。

```java
PagingData<Material> page = dao.selectFrom(Material.class, "m")
        .orderByAsc("id")
        .findPaging(Material.class, new SimplePaging()
                .setPageIndex(1).setPageSize(20).setRequireTotals(true));
```

使用 U1 的数据，第一页有 7 行，总数也是 7。第 7 号属于 T2，不在结果内。这里假设应用已配置强制租户策略。页大小只限制本次返回的行数，不决定用户可以看到哪些行。

### 必须恰好更新一条记录

```java
@TargetOption(entityClass = Order.class)
class ConfirmOrder {
    @Eq(require = true) Long id;
    @Eq(value = "status", require = true) String expectedStatus;
    @Update(value = "status", require = true) String nextStatus;
}

ConfirmOrder req = new ConfirmOrder();
req.id = 42L;
req.expectedStatus = "PENDING";
req.nextStatus = "PAID";
dao.uniqueUpdateByQueryObj(req);
```

只允许把可见范围中 42 号订单从 PENDING 改为 PAID。漏传 id 时，在执行前指出 `ConfirmOrder.id` 缺失。别人已经改过状态时命中 0 条，调用失败。若接口允许重复确认，使用 singleUpdate 并处理 false。0 条只能说明没有符合全部条件的记录，不能据此断定记录不存在。

### 批量修改或删除

```java
if (selectedIds == null || selectedIds.isEmpty() || selectedIds.stream().anyMatch(Objects::isNull)) {
    throw new IllegalArgumentException("请选择有效的订单 ID");
}
int changed = dao.updateTo(Order.class)
        .set("status", "CLOSED")
        .eq("status", "EXPIRED")
        .in("id", selectedIds)
        .maxAffected(100)
        .update();
```

批量请求 DTO 可用 `@In(value = "id", require = true)` 声明必须生成 ID 条件，入口仍要校验元素。空选择不得退化为处理所有过期订单。批量删除遵循相同规则。只有 1 条记录也仍需有效业务条件。

- **定位目标** 只计实际生效的业务条件。SET 字段、租户或组织强制范围、逻辑删除标记、恒真条件、分页限制都不能独自证明用户选定了目标。更新还需要至少一个有效赋值。
- **核对数量** 以实际影响行数为准。即使预检查只有 100 条，写入时增加到 101 条，也要回滚整个事务。批量上限只能收紧服务端限制。
- **保护范围** 列表、计数、预检查和写入都应用相同的可信范围。修改归属时还要检查新归属。组织权限组只在相应请求被解析时参与，不能替代独立强制策略。
- **隔离临时值** `withCtxVar`、`setContext`、`@CtxVar` 可以传筛选值，不能关闭安全模式、放宽行数上限或替换可信身份。普通业务接口不接受客户端传入的安全开关。旧版 `disableSafeMode()` 的维护脚本应单独审查，不能照搬为普通业务写法。

## 多次读写一起提交

**U11 · 确认订单并新增操作日志。** 基础请求负责按主键和原状态更新。服务方法追加版本校验、更新时间和版本递增。订单修改成功后新增一条日志，两次写入必须一起成功。

查询回调回答“这次额外查什么、改什么”，事务回答“哪几次数据库操作需要一起提交”。只想加一个条件，用[附加请求或回调](#基础查询不够用时)即可。需要多次写入一起回滚时，在服务方法中划定事务。

### 新增一条记录

已有实体可以直接创建。示例假定 OrderLog 提供接收订单 ID、动作和时间的构造器。

```java
OrderLog saved = dao.create(new OrderLog(orderId, "CREATED", now));
```

多个页面都需要的创建校验放在创建请求或服务的公共逻辑中。操作人、租户等可信值由服务端提供。只为本次调用补充一项值时，在创建前设置实体或请求，不要把查询回调当作创建事件。

### 声明式事务配合更新回调

沿用[确认订单请求](#必须恰好更新一条记录)。假设 Order 有 lastUpdateTime 和业务版本字段 revision，调用时传入读取订单时看到的版本号。这里的 revision 由业务维护。

```java
@Transactional
public OrderLog confirm(ConfirmOrder req, long expectedRevision) {
    return confirmAndLog(req, expectedRevision);
}

private OrderLog confirmAndLog(ConfirmOrder req, long expectedRevision) {
    LocalDateTime now = LocalDateTime.now();
    Consumer<UpdateDao<Order>> extra = q -> q
            .eq(Order::getRevision, expectedRevision)
            .set(Order::getRevision, expectedRevision + 1)
            .set(Order::getLastUpdateTime, now);

    dao.uniqueUpdateByQueryObj(req, extra);
    return dao.create(new OrderLog(req.id, "CONFIRMED", now));
}
```

这里假设 req 由服务端构造，限定 PENDING → PAID。订单 42、版本 7 只在原状态和版本同时匹配时改为 PAID、版本 8。第二次用版本 7 提交应失败，不新增日志。日志写入抛出运行时异常时，订单也回滚。声明式入口应通过 Spring 代理调用。

### 编程式事务复用相同的业务动作

如果调用前还有参数校验、远程读取等工作，只想让最后两次数据库写入处于事务中，可以使用已有 Spring 的 `TransactionTemplate`。假设 transactionTemplate 使用与 DAO 相同的事务管理器。

```java
public OrderLog confirmInTransaction(ConfirmOrder req, long expectedRevision) {
    validateConfirmation(req);
    return transactionTemplate.execute(status ->
            confirmAndLog(req, expectedRevision));
}
```

两个入口任选其一。模板默认参与已有事务。若外层已经开启事务，模板前的校验也可能在该事务内。失败时让运行时异常继续抛出；如果业务必须捕获异常并正常返回，应在回调内调用 `status.setRollbackOnly()`，不要向调用者报告成功。

**注意分批提交。** 需要全部回滚时使用参与当前事务的 `batchCreate(rows)`。带 commitBatchSize 的分批重载会挂起外层事务，已经独立提交的批次无法随外层撤销。数据库回滚也无法撤回已经发送的外部消息。

### 删除时再加一个业务条件

```java
@TargetOption(entityClass = Order.class)
class DeleteDraft {
    @Eq(require = true) Long id;
}

Consumer<DeleteDao<Order>> draftsOnly = q -> q.eq(Order::getStatus, "DRAFT");
boolean removed = dao.singleDeleteByQueryObj(req, draftsOnly);
```

这里 req 是已给 id 赋值的 DeleteDraft。目标为可见草稿时返回 true，状态已变时返回 false，缺少 id 时直接报错。附加的草稿条件不能替代必填主键。删除与日志需要原子性时，可像确认订单一样放进同一个事务，只在 removed 为 true 时记录删除日志。

### 扩展超出已有注解时

- **已有字段，只缺一个筛选值。** 优先给基础请求赋值。额外变量只有被注解或表达式引用时才会产生作用。
- **已有操作，只缺一段组合。** 先试附加 DTO，然后把运行时分支封装为有业务名称的 Java 回调，供分页、计数和报表复用。只让它做当前操作允许的事情。
- **已有表达式，缺一个数据库函数。** 优先使用 fieldExpr、paramExpr 或 whenExpr。需要手写片段时，如 `q.where("o.amount >= :?", minAmount)`，把别名和适用数据库写在扩展说明中，值作为参数传入。
- **多个项目反复需要同一新操作。** 再考虑独立扩展。先写注解用法、等价 Lambda、支持的目标类型、空值规则和不支持时的错误。扩展必须保留参数绑定和强制范围。插件注册方式另行评审，业务方不需要继承整个 DAO 实现。

## 规则速查

| 想表达什么 | 写在哪里 | 怎么写 |
|---|---|---|
| 两个独立输入必须都满足 | 两个字段 | 各自写条件即可，默认 AND |
| 一个输入匹配多列 | 字段 | `@OR` 或 `@AND`，只影响当前字段 |
| 定义具名组 | 类 | `@OR(name = "search")`，类上可重复声明不同名称 |
| 组嵌入另一组 | 类 | `@AND(name = "pair", parent = "visible")` |
| 一个条件加入组 | 操作注解 | `@Eq(value = "creator", group = "visible")` |
| 当前字段的条件连同括号一起加入组 | 字段 | `@OR(group = "search")`，显式指定归属的操作除外 |
| 排除一组匹配结果 | 逻辑注解 | `not = true`，注意 SQL 中 NULL 取反仍可能是未知 |
| 有条件地启用组 | 逻辑注解 | `condition = "#enabled"`，为假时跳过整组及兜底 |
| 组启用但缺少必要参数 | 逻辑注解 | `minConditions = 1, unless = "1=2"`，不足时整组替换为假 |

### 常见问题

- **为什么调换字段位置没改变括号？** 6.0 以声明归属为准。想把两个输入放在同一个 OR，给它们指定相同的组名。
- **为什么传了两个组织仍然条件不足？** 一个 IN 只算一项。局部子树和生效的子组各算一项。子组产生兜底也算一项。独立恒假谓词不计数。
- **为什么设置了兜底却没执行？** condition 为假表示停用，只有启用后条件数量不足才触发 unless。没设置兜底且数量不足会报错。not 不反转兜底。
- **为什么有条件没有跟随字段一起关闭？** 操作自身写了 group，就直接进入那个组，参见 U3。
- **为什么提示组不存在？** 检查大小写、父组以及定义该组的请求是否一起传入。类上写 name 和 parent，字段上写 group。父类已定义的组可以直接引用，无需重复定义。
- **为什么只想过滤金额，结果整组订单都消失了？** 输入行用 WHERE，单项指标用 when 或 whenExpr，筛选已算出的分组用 havingOp。condition 决定是否启用注解。

## 迁移对照

| 4.4 写法 | 6.0 迁移 | 审查点 |
|---|---|---|
| 跨字段 OR 至 END | 类级 OR(name) 与各操作 group | END 默认含本字段，containCurrentField=false 时排除本字段 |
| OR(autoClose=true) | 字段 OR | 不影响下一字段 |
| OR(group="x") 隐式合并 | 类级 OR(name="x") 显式定义，按原树配置成员 | 需要逐条计数时给每个操作写 group，整体计数时给字段写 group |
| 类级 DaoLogicGroup | 按 logicOp 改为 AND 或 OR | 保留 parent、condition、minConditions、unless，remark 迁到 desc |
| 字段级 DaoLogicGroup | 提升为类级具名组或保留为局部组 | 含当前字段变量的条件必须重写，不能直接搬到类上 |
| fieldFuncs、paramFuncs | fieldExpr、paramExpr 引用 `C.ORIGIN_EXPR` | 动态 Func.condition 逐例审查，不能丢弃启用条件 |
| Case.When、whenOptions | Case.Branch、value | 简单 CASE 显式写 `column = C.ORIGIN_EXPR`，搜索 CASE 留空 |
| @CtxVar、setContext、线程与全局变量 | 保留来源，优先在本次操作显式传参 | 检查同名覆盖、forceOverride 和严格作用域，跨对象可明确读主请求 |
| safeMode、disableSafeMode、负数限制 | 普通查询有界，明确选择单条或批量写入 | 盘点维护脚本和历史导出入口，强制数据范围始终有效 |
| 生成请求父类及子类 | 先更新生成规则，再生成、编译并对照范围 | 禁止手改生成文件，保留 4.4 产物作对照 |

旧写法中的裸 OR 和新局部 OR 同名，单靠编译无法发现跨字段语义变化。升级前必须据旧版源码、父类与实际条件树做清单，未确认归属的范围条件不得自动迁移。
