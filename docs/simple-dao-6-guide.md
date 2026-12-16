# Simple DAO 6.0 用户手册（设计第一稿）

**6.0.0 环境要求**　构建和运行均需 JDK 25 或更高版本。Maven 使用 `--release 25` 编译，无需启用预览功能。

> **设计预览，尚未发布。** 本页用示例约定 6.0 的用法。当前 4.x 项目请使用[快速接入](../quickstart.md)和[现行手册](../manual.md)。尤其不要把 6.0 的裸 `@OR` 直接复制到 4.x，它在旧版会影响后续字段。

**想看真实结果？** [运行手册基准测试](#运行手册基准测试)。U1～U18 都有数据库用例。沿用 4.4 的业务基线，JSON 增强使用 6.0 分支实现。新语法与旧版替代写法的区别见[测试对照表](../openspec/changes/c20261213-1135-simple-dao-6/test-plan.md#手册可执行基线)。

## 第一次查询

假设项目已注入 `SimpleDao dao`，物料实体叫 `Material`，当前只查看租户 T1 的数据。列表页要找“名称包含 blue 的已启用物料”，先写两个筛选条件。

```java
@TargetOption(entityClass = Material.class, alias = "m")
class SearchReq {
    @Contains("name") String keyword;
    @Eq Boolean enabled;
}
```

在服务方法里传值并查询。

```java
SearchReq req = new SearchReq();
req.keyword = "blue";
req.enabled = true;
List<Material> rows = dao.findByQueryObj(Material.class, req);
```

普通条件默认同时满足。`@Contains("name")` 用 keyword 搜实体的 name，`@Eq` 自动匹配同名的 enabled。按[下方数据](#示例数据)，命中 1、4。把 keyword 留空，只按启用状态查。把 enabled 设为 false 会查停用记录，设为 null 才会忽略这个筛选。

**现在让同一个搜索框也能搜编码。** 只替换 keyword 字段上的注解，服务方法不用改。

```java
@OR
@Contains("name")
@Contains("code")
String keyword;
```

现在命中 1、2、4、6。第 5 行虽然名称匹配，仍因停用被排除。只做普通查询，看到这里就够了。

## 按需求找写法

| 你接下来要做什么 | 直接看这里 |
|---|---|
| 批量输入名称或 ID | [多个名称或ID模糊匹配](#多个名称或id模糊匹配) |
| 翻页或加筛选 | [分页](#列表查询) · [常见注解](#常见查询先选注解) · [查询优化](#查询慢时先检查什么) |
| 不改原请求，给另一个页面加条件 | [附加请求与 Java 扩展](#基础查询不够用时) · [嵌套对象](#嵌套对象与回调) |
| 组合 AND、OR | [跨字段组合](#跨字段组合) · [组织和人员配对](#组织和人员配对) · [一个字段加入多个组](#一个字段加入多个组) |
| 做统计或临时传值 | [条件报表](#条件报表) · [本次查询传变量](#本次查询传变量) · [表达式](#字段与参数表达式) · [变量速查](#变量速查) |
| 操作 JSON 字段 | [全部场景速查](#json-场景速查) · [查子字段和数组](#从-json-字段查询和取值) · [分组统计](#按-json-子字段统计) · [带版本更新](#修改-json-并检查版本) |
| 新增、修改、删除 | [按条件更新 JSON](#按条件更新) · [安全查询与写入](#安全查询与写入) · [新增及事务](#多次读写一起提交) |
| 防止重复加款，按旧版本改金额 | [乐观锁与增量更新](#乐观锁与增量更新) |
| 跨表筛选和汇总 | [多表明细](#多表明细) · [多表分组报表](#多表分组报表) · [变量组合查询](#变量组合查询) |
| 排查问题或升级 | [规则速查](#规则速查) · [常见问题](#常见问题) · [从 4.4 迁移](#迁移对照) |

## 列表查询

**U1 · 把刚才的列表改为分页。** 继续用刚才的 req。只需要分页时，给原查询加一个分页对象。

```java
SimplePaging paging = new SimplePaging()
        .setPageIndex(1).setPageSize(2).setRequireTotals(true);
PagingData<Material> page = dao.findPagingDataByQueryObj(Material.class, req, paging);
```

这次总数为 4，每页最多两条。要保证每次都按相同顺序翻页，指定稳定排序。下面用主键升序，替换上一段的 page 赋值即可。

```java
PagingData<Material> page = dao.selectFrom(Material.class, "m")
        .appendByQueryObj(req)
        .orderByAsc("id")
        .findPaging(Material.class, paging);
```

等价条件为 `(name LIKE '%blue%' OR code LIKE '%blue%') AND enabled = true`。把 enabled 移到第一行不会改变结果。keyword 为空时忽略整个搜索框，enabled 仍有效。

### 多个名称或ID模糊匹配

**U1 · 在一个搜索框输入多个名称或 ID 片段。** 例如输入 `blue` 和 `2`，希望同时找到名称中有 blue 的物料和 ID 中有 2 的物料。只传一个列表，名称和 ID 不用分开填。

```java
QueryMaterialReq req = new QueryMaterialReq();
req.setContainsNameOrIdList(List.of("blue", "2"));
req.setEnabled(true);
List<Material> rows = dao.findByQueryObj(Material.class, req);
```

按[示例数据](#示例数据)，名称命中 1、4，ID 命中 2。停用的 5 和其他租户的 7 都不会返回。6 只有编码包含 blue，不参与这次搜索。按 ID 升序、每页两条，第一页为 1、2，第二页为 4，总数为 3。

| 传给 `containsNameOrIdList` 的值 | 在 T1 只查已启用物料时的结果 |
|---|---|
| `List.of("blue", "2")` | 1、2、4 |
| `List.of("blue", "1", "blue")` | 1、4，同一条记录只返回一次 |
| `List.of()` 或 `null` | 1、2、3、4、6、8，保留启用和租户条件 |

**什么时候有这个字段？** 6.0 沿用 4.3.0 的查询模板约定。实体同时实现 `NamedObject` 和 `Identifiable`，且字符串属性 `name` 与单一字符串或数字主键分开时，完整查询请求提供 `List<String> containsNameOrIdList`。名称就是主键、复合主键、已有同名字段或名称与主键中任一字段由逻辑分组管理时，不额外生成。只搜一个词也传列表。已知完整 ID 时优先用 `idList` 精确查询。

**自己写请求时**，假设实体别名为 `m`、主键为 `Long` 或 `Integer`，字段这样声明：

```java
@Schema(title = "名称或ID", description = "多个名称或ID模糊匹配")
@OR
@Contains("name")
@Contains("cast(m.id as String)")
List<String> containsNameOrIdList;

@Eq Boolean enabled;
```

字符串主键把第二个条件换成 `@Contains("id")`。每个关键词分别匹配名称和 ID，两个词产生四个用 OR 连接的条件，组外仍用 AND。普通标量字段会自动逐项匹配，不需要 `@ForceSplitCondition`。数字 ID 用标准 JPQL `CAST` 转成文本，关键词始终按字符串绑定。

另外两组[基准数据](../simple-dao-examples/src/test/resources/guide6/fixtures.sql)分别验证了这些情况：

- **Integer** 主键传 `["blue", "203"]` 命中 88 和 12034。单独传 `["0203"]` 无结果，前导零会保留。
- **String** 主键传 `["blue", "A-12"]` 命中 `B-88` 和 `A-12034-X`。只传 `["2034"]` 也能命中后者。

6.0 设计中字段上的 `@OR` 仅在当前字段内生效。[可执行基准](../simple-dao-examples/src/test/java/com/levin/commons/baseline/GuideBaselineTest.java)用手写请求和旧版 `@OR(autoClose = true)` 验证查询结果，模板生成规则留待 6.0 生成器验收。

### 示例数据

物料示例共用下表，系统已应用可信租户范围。每例独立查询，未显式排序时只比较命中集合。制作和销售两列都按“组织 / 人员”展示，横线表示 NULL。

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

### 第一步，复用已有请求

直接复用[列表查询](#列表查询)中的 SearchReq。基础请求不需要知道将来还会增加哪些筛选。

```java
SearchReq base = new SearchReq();
base.keyword = "blue";
base.enabled = true;
List<Material> rows = dao.findByQueryObj(Material.class, base);
```

命中 1、2、4、6。未指定排序时只比较命中集合。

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

沿用 4.x 的 Consumer 参数传递方式。6.0 的 `or(...)` 和 `and(...)` 在回调结束时自动闭合。可复用的是条件定义，每次查询分别创建构建器。

```java
var pairs = List.of(new Pair("A", "U"), new Pair("B", "V"));
Consumer<SelectDao<Material>> match = assignedTo(pairs);
Consumer<SelectDao<Material>> order = q -> q.orderByAsc(Material::getId);
var paging = new SimplePaging().setPageIndex(1).setPageSize(2).setRequireTotals(true);

PagingData<Material> page = dao.findPagingDataByQueryObj(
        Material.class, base, paging, match, order);
```

命中 1、2、4，第一页是 1、2，总数 3。第 6 行是 (A,V)，必须排除。再把上一步的 extra 放到 match 前面，结果为空。扩展不需要先查出列表再在 Java 中筛选。

### 追加条件的位置

沿用[跨字段组合](#跨字段组合)的 TwoInputs，name 为 blue、code 为 blue-2、enabled 为 true。假设另有一条规则要匹配 id 为 6 的物料。

| 调用 | 逻辑 | 命中 ID |
|---|---|---|
| 不扩展 | 启用 AND (名称匹配 OR 编码匹配) | 1、2、4 |
| `.eq(Material::getId, 6L)` | 启用 AND (名称匹配 OR 编码匹配) AND id=6 | 空 |
| `.group("search", g -> g.eq(Material::getId, 6L))` | 启用 AND (名称匹配 OR 编码匹配 OR id=6) | 1、2、4、6 |

本例假定服务端已允许向 search 追加条件。默认只允许从根部追加，业务组须明确开放，权限组不能开放。查询对象上的局部 OR 只包住当前字段，外部不能靠紧邻字段或回调顺序加入它。找不到组、组不开放、查询对象与扩展的目标类型不一致时，在发出 SQL 前报告错误。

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
dao.selectFrom(Material.class, "m")
    .eq(Material::getEnabled, true)
    .or(g -> g.eq(Material::getProdUser, "U")
              .eq(Material::getSalesUser, "U"))
    .find(Material.class);
```

如果业务方法偶尔需要加一个条件，可以把注解和 Java 条件混用。这里 req 是 U1 的 SearchReq，keyword 为 blue，enabled 为 true。额外限制 id 大于 2，结果为 4、6。

```java
dao.selectFrom(Material.class, "m")
    .appendByQueryObj(req)
    .gt(Material::getId, 2L)
    .find(Material.class);
```

普通追加条件默认与原条件相与。想扩大搜索框的匹配范围，请看[追加条件的位置](#追加条件的位置)。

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

以下 `withCtxVar`、`DaoVars`、`#_query` 和同名处理是 6.0 第一稿写法。4.4 已有 `setContext`、`@CtxVar` 和内置字段变量，详见[旧手册第六章](../manual.md#6-动态变量与上下文变量)。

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

多个值用 `setContext` 一次设置，单个 `withCtxVar` 只增补或替换一个键。先设置上下文，再追加请求、选择结果类型并执行。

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

以下是 6.0 第一稿规则，方便调用方预测最终取值。

1. 框架保留名、内置函数和可信范围由框架管理。试图用普通参数改写这些值应报错。
2. 普通业务变量先取本次显式传值，再取 `@CtxVar` 导出值，再取当前 DTO 同名属性，最后取允许的全局配置默认值。默认不读取线程变量。要准确读取原字段，明确写 `#_query.threshold` 或 `#_this.threshold`。普通 DTO 的隐式字段绑定仍取该字段，不因同名变量改变。
3. 对同一个键重复调用 `withCtxVar` 时，使用最后一次显式值。两个不同来源的注解同名导出时报冲突，不能靠字段排列决定。旧版 `forceOverride` 的默认覆盖行为需在迁移时逐项检查。
4. 已显式提供 null 不继续回退。启用的必需比较值缺失或为 null 时报告变量名和使用位置。可选比较通过 condition 明确跳过，判断数据库空值用 IsNull。缺失的可选开关用 `#showAmount == true`，未提供时不启用。
5. 本次操作的列表、COUNT、预检查和实际写入共用同一份已绑定值。子查询可读取外层显式传值，自己的变量不回写外层。新建构建器后不继承上次临时值。
6. 受信身份由请求入口统一绑定，DAO 自动读取。异步任务只传所需值，在任务内新建查询，不复制整份线程上下文。迁移旧系统时，如确需读取线程变量，在接入层显式提取指定值，再通过 `setContext` 或 `withCtxVar` 传入。全局上下文只放稳定配置。保留[严格作用域](严格表达式求值作用域.md)，启用后排除线程、全局和 Bean 解析，保留显式传值、请求对象、允许的导出及内置函数。权限判断始终使用可信策略。

### 当前用户、租户和组织如何自动注入

6.0 设计中，应用在认证成功后统一绑定不可变身份快照。请求内调用 `dao.findByQueryObj(...)` 无需重复传入身份。业务筛选仍用 `@CtxVar` 或 `withCtxVar`，不能改写身份和权限。

以下是接入层示意，`Identity` 由应用定义。绑定键私有，只有受信入口能建立作用域。

```java
private static final ScopedValue<Identity> CURRENT = ScopedValue.newInstance();

private void onAuthenticated(Identity verifiedIdentity) {
    ScopedValue.where(CURRENT, verifiedIdentity).run(this::handleRequest);
}

// DAO 上下文提供器在每次操作开始时调用
Identity currentIdentity() {
    return CURRENT.get();
}
```

提供器在 `handleRequest()` 内被调用。作用域退出后绑定自动失效，嵌套调用退出后恢复外层身份。需要身份的操作若缺少绑定，必须拒绝执行。

[JDK 25 的 ScopedValue](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/ScopedValue.html) 已是正式 API。普通线程池任务不会自动继承绑定。需要异步执行时，由受信任务入口显式建立作用域。不要将数据库连接或事务放入身份快照。

## 安全查询与写入

**U9 · 先选业务动作。** 普通列表给出页大小。修改或删除时，先说清要处理哪些记录，再说明允许影响几条。普通调用沿用安全默认值。以下为第一稿约定的行为，示例中的 20、100 是本次业务选择的上限。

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

可以。U1 中启用条件和关键词都为空时，仍允许在本租户内按页浏览。分页大小必须为正且不超过服务端配置。未指定大小时采用服务端有界默认值。6.0 普通分页入口拒绝零或负的页大小。大批量导出采用稳定排序、分批读取，每批都应用同一数据范围。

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

- **搜索框不填时会查什么？** U1 只保留启用状态。若用户必须输入关键词，给必需的比较设置 `require = true`。空值要报错还是允许浏览，取决于该接口用途。
- **为什么一个页面加了筛选，其他页面也跟着变了？** 检查是否把页面专属条件写进共享请求。把它移到附加 DTO，只在该页面传入。
- **为什么列表和总数不一致？** 检查两次调用是否传入了相同的附加对象和回调。需要两者时优先一次分页取回，避免手工拼两套筛选。
- **为什么改了 0 条？** 检查主键、旧状态、版本与可信范围。允许未命中用 singleUpdate，必须命中用 uniqueUpdate。不要通过移除范围条件重试。

- **为什么调换字段位置没改变括号？** 6.0 以声明归属为准。想把两个输入放在同一个 OR，给它们指定相同的组名。
- **为什么传了两个组织仍然条件不足？** 一个 IN 只算一项。局部子树和生效的子组各算一项。子组产生兜底也算一项。独立恒假谓词不计数。
- **为什么设置了兜底却没执行？** condition 为假表示停用，只有启用后条件数量不足才触发 unless。没设置兜底且数量不足会报错。not 不反转兜底。
- **为什么有条件没有跟随字段一起关闭？** 操作自身写了 group，就直接进入那个组，参见 U3。
- **为什么提示组不存在？** 检查大小写、父组以及定义该组的请求是否一起传入。类上写 name 和 parent，字段上写 group。父类已定义的组可以直接引用，无需重复定义。
- **为什么只想过滤金额，结果整组订单都消失了？** 输入行用 WHERE，单项指标用 when 或 whenExpr，筛选已算出的分组用 havingOp。condition 决定是否启用注解。

## 乐观锁与增量更新

**U12 · 只给当前版本的已支付订单加一次金额。** 订单 1 的金额是 20.00，版本为 7。用户要加 5.25，传入的是增量 5.25 和读到的旧版本 7。不要在 Java 里先算出 25.25 再覆盖整列。

```java
@TargetOption(entityClass = Purchase.class, alias = "o")
class AdjustAmount {
    @Eq(require = true) Long id;
    @Eq(value = "status", require = true) String expectedStatus = "PAID";

    @Eq(value = "revision", require = true)
    @Update(value = "revision", incrementMode = true, paramExpr = "1", condition = "")
    Integer expectedRevision;

    @Update(value = "amount", incrementMode = true,
            convertNullValueForIncrementMode = false, require = true)
    BigDecimal delta;
}

AdjustAmount change = new AdjustAmount();
change.id = 1L;
change.expectedRevision = 7;
change.delta = new BigDecimal("5.25");
boolean changed = dao.singleUpdateByQueryObj(change);
```

同一个 expectedRevision 上的 Eq 用旧值定位，Update 固定加 1。这里的 revision 是业务显式维护的非空版本列。服务端强制附加租户 T1。简化后的写入如下，单条操作可能另有行数预检查。

```sql
UPDATE guide_order
SET amount = amount + :delta, revision = revision + 1
WHERE id = :id AND status = :expectedStatus
  AND revision = :expectedRevision AND tenant = :tenant
```

| 操作 | 结果 | 数据库金额 / 版本 |
|---|---|---|
| 首次提交版本 7，增加 5.25 | true | 25.25 / 8 |
| 重复提交版本 7 | false，使用 uniqueUpdate 则抛异常 | 25.25 / 8 |
| 使用版本 8，增量为 -2.75 | 成功 | 22.50 / 9 |
| 条件不符或其他租户 | 未命中 | 两列都不变 |

- **并发写入** 两个事务都读到版本 7，分别增加 5.25、9.75。最终只能是 25.25 / 8 或 29.75 / 8。失败后先核对最新状态和业务是否已处理，不能无条件换新版本重试。乐观锁不能代替跨请求的业务幂等键。
- **扣减不能透支** 可在版本条件之外追加 `.gte("amount", debit)`，并用负增量扣减。余额不足时版本也不应前进。
- **空值与精度** 上例要求原金额非空，关闭空值转零。若允许 NULL 起算，4.4 默认会生成 COALESCE，PostgreSQL 已验证 NULL 加 3.50 为 3.50。H2 默认转零路径曾把 20.00 加 5.25 保存为 25.00，尚未修复。H2 并发基准使用非空列语义，保留精确到分的断言。
- **条件追加** 同一次写入可给 JSON 数组追加事件并按开关拼接备注。版本不符时不追加任何内容。参见 `u12_jsonAndConditionalStringAppendShareTheSameVersion`。

## 多表明细

**U13 · 订单和组织都有 id，怎样同时取出？** 给订单取别名 o，组织取别名 g。通过 domain 指明每一列来自哪张表，Java 字段名用于区分结果。组织编码在不同租户可重复，关联条件必须同时匹配租户。

```java
@TargetOption(entityClass = Purchase.class, alias = "o",
    joinOptions = @JoinOption(entityClass = Organization.class, alias = "g",
        type = Fetch.JoinType.Inner,
        onExpr = "o.org = g.code and o.tenant = g.tenant"))
class OrderDetail {
    @Select(value = "id", domain = "o") Long orderId;
    @Select(value = "id", domain = "g") Long orgId;
    @Select(value = "name", domain = "g") String orgName;
    @Eq(value = "status", domain = "o") String status = "PAID";
    @Eq(value = "code", domain = "g") String code;
}

OrderDetail req = new OrderDetail();
var page = dao.<Purchase>forSelect(req).orderByAsc("o.id")
        .findPaging(OrderDetail.class,
            new SimplePaging().setPageSize(3).setRequireTotals(true));
```

在基准数据中，租户 T1 共 4 张已支付订单。首页订单号为 1、4、7，组织主键为 11、11、13。设置 `req.code = "C"` 后重新构建查询，只返回 Gamma 的两笔订单。若某个编码意外关联出两行，先核对 ON 中的租户和业务键，避免用 DISTINCT 掩盖错误。

## 多表分组报表

**U14 · 没有订单的组织也要显示。** 从组织表开始 LEFT JOIN 订单，用 `@Count(value = "id", domain = "o")` 统计实际订单数。直接 COUNT(1) 会把没有订单的组织占位行也计入。

```java
@TargetOption(entityClass = Organization.class, alias = "g",
    joinOptions = @JoinOption(entityClass = Purchase.class, alias = "o",
        type = Fetch.JoinType.Left,
        onExpr = "o.org = g.code and o.tenant = g.tenant"))
class OrganizationReport {
    @GroupBy(value = "name", domain = "g") String orgName;
    @Count(value = "id", domain = "o") Long orders;
    @Sum(value = "amount", domain = "o", whenExpr = "o.status = :paidState")
    BigDecimal paid;
    @Avg(value = "amount", domain = "o") Double average;
    @Min(value = "amount", domain = "o") BigDecimal lowest;
    @Max(value = "amount", domain = "o") BigDecimal highest;
    @Ignore @CtxVar String paidState = "PAID";
}
```

本例名称在租户内唯一。实际业务若允许重名，应同时按组织主键分组。这里只按支付状态统计金额，包含标记 deleted 的 PAID 40，口径与 U7 不同。

| 组织 | 订单数 | 已支付金额 | 平均 | 最小 | 最大 |
|---|---:|---:|---:|---:|---:|
| Alpha | 4 | 60 | 65 | 20 | 120 |
| Beta | 2 | 0 | 75 | 50 | 100 |
| Empty | 0 | 0 | NULL | NULL | NULL |
| Gamma | 2 | 30 | 30 | 30 | 30 |

只要至少两单的组织，按全部订单金额倒序，每页两组。

```java
var page = dao.<Organization>forSelect(new OrganizationReport())
        .having("count(o.id) >= :?", 2L)
        .orderByDesc("sum(o.amount)")
        .findPaging(OrganizationReport.class,
            new SimplePaging().setPageSize(2).setRequireTotals(true));
```

总数为 3 组。第一页 Alpha、Beta，第二页 Gamma。把支付条件移到 WHERE 会影响全部指标并移除空组织。

## 变量组合查询

**U15 · 在一次查询里同时使用计算变量、动态别名与绑定参数。**

```java
class RuntimeFilter {
    @Ignore @CtxVar(varName = "lowerBound", value = "#_fieldVal + 1")
    Integer start = 1;

    @Where(paramExpr = "m.id >= ${:lowerBound} and m.id < ${:upperBound}",
           condition = "#_isQuery")
    Boolean range = true;

    @Eq(value = "enabled", domain = "#!spel: #tableAlias",
        condition = "#_isQuery && #_fieldVal != null")
    Boolean enabled = true;
}

var rows = dao.selectFrom(Material.class, "m")
        .setContext(new HashMap<>(Map.of("tableAlias", "m", "upperBound", 5)))
        .appendByQueryObj(new RuntimeFilter())
        .orderByAsc("id").find(Material.class);
```

start 保持 1，导出的下界为 2，临时上界为 5，命中 2、3、4。还可对照基准中的 `u15_namedValuesAndTrustedColumnReplacement`，固定的列名进入查询文本，含单引号的姓名仍作为参数绑定。旧版线程变量迁移与全局配置隔离见[变量速查](#变量速查)。

## JSON 场景速查

**第一次使用，先看三件事。** `value` 写实体属性名，`jsonPath` 写该列内部的位置，Java 字段提供筛选值或接收结果。例如 `@Eq(value = "profile", jsonPath = "$.city") String city;` 表示用传入的 city 筛选 profile 里的城市。只改城市时把 Eq 换成 Update，再给请求加上必填主键。

| 你想做什么 | 推荐从这里开始 |
|---|---|
| 实体保存对象、列表，新增一条记录，读取整列 | [映射与新增](#映射与新增) |
| 查嵌套对象、数组下标、特殊键名 | [路径怎么写](#路径怎么写) |
| 用注解组合城市、标签和普通字段 | [子字段查询](#从-json-字段查询和取值) |
| 比大小、查区间、排除某个值、匹配文字 | [比较与文本搜索](#比较与文本搜索) |
| 查任一标签、全部标签、排除标签、对象数组里的属性 | [数组多选](#数组多选) |
| 区分缺键、JSON null、空数组和 SQL NULL | [空值怎么查](#空值怎么查) |
| 只返回一个值、一个对象或一段数组，分页展示 | [选择返回内容](#选择返回内容) |
| 把普通列拼成 JSON，或将多行汇总成一个数组或对象 | [构造和聚合 JSON](#构造和聚合-json) |
| 按 JSON 属性分组、求和、取极值、条件统计 | [统计子字段](#按-json-子字段统计) |
| 关联表里的 JSON、排序、动态参数、子查询 | [和其他查询条件组合](#和其他查询条件组合) |
| 一次改多个路径、保留其他键、只插入或只替换 | [局部修改怎么选](#局部修改怎么选) |
| 补丁合并、删除键、清空整列 | [合并对象和删除键](#合并对象和删除键) |
| 追加事件、按下标插入、避免重复追加 | [修改数组](#修改数组)和[乐观锁](#乐观锁与增量更新) |
| 同一输入同时比较旧值并写入另一个 JSON 字段 | [跨字段更新](#按条件更新) |
| 按 JSON 条件修改普通列、删除整行、限制数据范围 | [按 JSON 条件写入](#按-json-条件写入) |
| 查询不命中、类型错误、方言支持、查看测试 | [排查与验证](#json-排查与验证) |

### 映射与新增

下面以 Java 25、Hibernate 7 和 PostgreSQL 为例。测试中的 Material 用 Map 保存 profile，Purchase 用对象列表保存 events。已有实体只需参考相应字段。数据库列应实际映射为 JSON 类型。

```java
// 放在实体类中
@JdbcTypeCode(SqlTypes.JSON)
Map<String, Object> profile;

@JdbcTypeCode(SqlTypes.JSON)
List<Map<String, Object>> events;
```

`@JdbcTypeCode` 来自 `org.hibernate.annotations`，`SqlTypes` 来自 `org.hibernate.type`。业务字段固定时也可以按项目映射使用值对象。测试配置启用了 `spring.jpa.properties.hibernate.query.hql.json_functions_enabled=true`。其他数据库先核对 Hibernate 方言和数据库版本。

```java
Material m = new Material();
m.id = 101L; // 使用自动生成主键的实体可省略
m.tenant = "T1"; // 示例值，实际由服务端提供
m.enabled = true;
m.name = "蓝色物料";
m.profile = Map.of(
        "city", "广州",
        "address", Map.of("district", "天河区"),
        "score", new BigDecimal("12.5"),
        "active", true,
        "tags", List.of("VIP", "A"));
dao.create(m);
Material saved = dao.selectFrom(Material.class).eq("id", m.id).findUnique(Material.class);
Object city = saved.profile.get("city");
```

这里 city 为 `广州`。直接传 Map、List、数值和布尔值，避免把对象先编码成字符串再保存。上面是独立的新增示例。U16～U18 使用各自重置的测试数据，不依赖 101 号记录。

### 路径怎么写

| JSON 内容 | 路径 | 含义 |
|---|---|---|
| `{"city":"广州"}` | `$` | 整个文档 |
| `{"address":{"district":"天河区"}}` | `$.address.district` | 嵌套对象里的区名 |
| `{"address-line":"天河路"}` | `$."address-line"` | 带连字符的键，Java 中写 `"$.\"address-line\""` |
| `{"tags":["VIP","A"]}` | `$.tags[0]` | 第一个元素，数组从 0 开始 |
| `{"tags":["VIP","A"]}` | `$.tags[*]` | 所有标签，供成员匹配 |
| `[{"action":"PAID"}]` | `$[0].action` | 根数组第一条事件的动作 |
| `[{"action":"PAID"}]` | `$[*].action` | 根数组各元素的动作 |

路径写固定常量，动态值走参数绑定。例如 `static final String CITY = "$.city";` 可同时用于查询、投影和更新。多表时别名单独写在 domain 中，不要把表名写进路径。路径选择单个位置不代表该位置一定是标量，`$.address` 仍可指向对象。

## 从 JSON 字段查询和取值

**U16 · 查广州的 VIP 物料。** 假设实体的 profile 已映射到 JSON 列。普通列写字段名，JSON 子字段再加一项 `jsonPath`。下面的数据表示一条记录。

```json
{"city":"广州","score":12.5,"active":true,"tags":["VIP","A"],"note":null}
```

```java
class ProfileSearch {
    @Eq(value = "profile", jsonPath = "$.city") String city;
    @Eq(value = "profile", jsonPath = "$.tags[*]") String tag;
}

ProfileSearch req = new ProfileSearch();
req.city = "广州";
req.tag = "VIP";
List<Material> rows = dao.selectFrom(Material.class, "m")
        .appendByQueryObj(req).find(Material.class);
```

在手册 JSON 测试中，结果只有 1 号。2 号的标签是 VIP_PLUS，3 号城市为上海，7 号属于其他租户。通配路径上的等值比较表示至少一个数组成员精确匹配。

**只需要名称和城市时**，在结果 DTO 中声明需要的列。下面直接沿用原请求。

```java
class MaterialItem {
    @Select("name") String name;
    @Select(value = "profile", jsonPath = "$.city") String city;
}

List<MaterialItem> items = dao.selectFrom(Material.class, "m")
        .appendByQueryObj(req).find(MaterialItem.class);
```

city 直接得到 Java 字符串 `广州`。如果目标是 JSON 对象或数组，通用投影会保留 JSON 文本。只查标量可显式选 `jsonValueSelect`，只查结构用 `jsonQuerySelect`。

**要区分数值、布尔值和同名字符串时**，使用带类型参数的链式比较。可以直接追加到原有注解查询。

```java
var query = dao.selectFrom(Material.class, "m")
        .appendByQueryObj(req)
        .jsonEq("profile", "$.active", true)
        .jsonGte("profile", "$.score", new BigDecimal("10"));
```

| 用户意图 | 推荐写法 |
|---|---|
| 比较数字 12.5 | `jsonEq("profile", "$.score", new BigDecimal("12.5"))` |
| 比较字符串 12.5 | `jsonEq("profile", "$.score", "12.5")` |
| 标签含完整成员 | `jsonContains("profile", "$.tags[*]", "VIP")` |
| 只判断 note 键存在，值允许为 JSON null | `jsonExists("profile", "$.note")` |
| 判断已存文档缺少 note 键 | `jsonNotExists("profile", "$.note")` |

### 比较与文本搜索

下表每个片段都可接在 `dao.selectFrom(Material.class, "m")` 后，再调用 `.count()` 或 `.find(Material.class)`。比较数字时传 Number，比较布尔值时传 true 或 false。不要把前端的所有输入都转成 String。

| 需求 | 调用片段 |
|---|---|
| 城市等于广州 | `.jsonEq("profile", "$.city", "广州")` |
| 城市存在且严格不等于广州 | `.jsonNotEq("profile", "$.city", "广州")` |
| 排除广州，同时接受缺少城市的文档 | `.jsonNotEqOrNull("profile", "$.city", "广州")` |
| 大于 10 / 大于等于 10 | `.jsonGt("profile", "$.score", 10)` / `.jsonGte("profile", "$.score", 10)` |
| 小于 20 / 小于等于 20 | `.jsonLt("profile", "$.score", 20)` / `.jsonLte("profile", "$.score", 20)` |
| 城市以“广”开头 | `.jsonTextLike("profile", "$.city", "广%")` |
| 文本不包含“测试” | `.jsonTextNotLike("profile", "$.city", "%测试%")` |

**可选范围**。只有输入了边界才加对应条件。下面查左闭右开区间，10 会被选中，20 不会。

```java
BigDecimal low = BigDecimal.TEN;
BigDecimal high = new BigDecimal("20");
var rows = dao.selectFrom(Material.class, "m")
        .jsonGte(low != null, "profile", "$.score", low)
        .jsonLt(high != null, "profile", "$.score", high)
        .find(Material.class);
```

U16 中数字 12.5 和字符串 "12.5" 分开匹配。LIKE 中的 `%` 和 `_` 是模式字符。想匹配完整标签请用数组成员查询，避免把 VIP_PLUS 一起选中。

### 数组多选

给定标签 `["VIP","A"]`，以下每个例子独立执行。数组列本身就是根数组时，路径改为 `$[*]`。对象数组可用 `jsonContains("events", "$[*].action", "PAID")` 比较元素中的标量属性。

```java
// 任一命中。这个片段使用当前运行时的 or/end 写法。
var any = dao.selectFrom(Material.class)
        .or()
            .jsonContains("profile", "$.tags[*]", "VIP")
            .jsonContains("profile", "$.tags[*]", "VIP_PLUS")
        .end().orderByAsc("id").find(Material.class);

// 两个都要有。默认 AND，不用额外声明逻辑组。
var both = dao.selectFrom(Material.class)
        .jsonContains("profile", "$.tags[*]", "VIP")
        .jsonContains("profile", "$.tags[*]", "A")
        .find(Material.class);

// 仅查询已有 tags 路径且不含 VIP 的文档
var excluded = dao.selectFrom(Material.class)
        .jsonExists("profile", "$.tags")
        .jsonNotContains("profile", "$.tags[*]", "VIP")
        .orderByAsc("id").find(Material.class);
```

| U16 中的可见记录 | tags | 任一命中 | 两个都要有 | 已有标签列表且不含 VIP |
|---|---|---|---|---|
| 1 | `["VIP","A"]` | 是 | 是 | 否 |
| 2 | `["VIP_PLUS"]` | 是 | 否 | 是 |
| 3 | `["VIP"]` | 是 | 否 | 否 |
| 4 | `[]` | 否 | 否 | 是 |

多选输入为空时先确定业务规则，可选筛选跳过，必选范围应拒绝或返回空集。成员比较支持字符串、数值和布尔值，不做整个对象的结构相等比较。

**同一个元素要满足两个条件时**，两次 jsonContains 可能分别命中不同元素。例如一个事件是 PAID、另一个事件的操作人是 U，不能据此断言 U 执行了 PAID。需要在同一个数组元素上应用联合谓词，可使用经过方言验证的 JSON_TABLE 展开或专用查询。

### 空值怎么查

| 已存内容 | `jsonExists("profile", "$.note")` | `jsonNotExists("profile", "$.note")` |
|---|---|---|
| `{"note":null}` | 命中 | 不命中 |
| `{}` | 不命中 | 命中 |
| `{"note":""}`、`{"note":[]}`、`{"note":{}}` | 命中 | 不命中 |
| 整列 SQL NULL | 用 `.isNull("profile")` 单独判断 | 不把整列空等同于缺键 |

只要 JSON null、不要缺键时，在 PostgreSQL 原生查询中可以使用 `jsonb_typeof(m.profile -> 'note') = 'null'`。查空数组可用 `m.profile -> 'tags' = '[]'::jsonb`。这两个是 PostgreSQL 专用表达式。不要用 `jsonEq(..., null)` 表示查空，空入参可能被默认过滤。

### 选择返回内容

| 列表页需要什么 | 调用片段 | 返回内容 |
|---|---|---|
| 完整文档 | `.jsonSelect("profile", "$", "document")` | JSON 文本 |
| 路径类型不固定 | `.jsonSelect("profile", "$.city", "city")` | 标量优先，结构回退到 JSON 文本 |
| 只取一个标量 | `.jsonValueSelect("profile", "$.city", "city")` | 城市名称 |
| 指定数值类型 | `.jsonValueSelect("profile", "$.score", "score", "returning BigDecimal(38,12)")` | 由 Hibernate 和数据库转换为数值 |
| 对象或数组 | `.jsonQuerySelect("profile", "$.tags", "tags")` | 如 `["VIP","A"]` |
| 事件列表第一项 | `.jsonValueSelect("events", "$[0].action", "firstAction")` | 第一个动作，查询目标为 Purchase |

只取一列时可直接用 `.findOne(String.class)` 等匹配的返回类型。多列一起返回时，别名要与结果 DTO 属性一致。要拿到确定的一行，先指定唯一条件。实体提供 getter 时也可写 `.jsonEq(Material::getProfile, "$.city", "广州")`，与字符串字段名写法等价。

```java
var page = dao.selectFrom(Material.class, "m")
        .jsonExists("profile", "$.city")
        .orderByAsc("id")
        .findPaging(MaterialItem.class, new SimplePaging()
                .setPageSize(2).setPageIndex(2).setRequireTotals(true));
```

U16 有 4 条可见记录带城市。第二页的两条记录都返回上海。分页前在数据库里筛选，列表只取所需字段。

### 构造和聚合 JSON

普通关系表的列也可以组装成 JSON。下面四个片段分别用于每行生成对象、每行生成数组、多行合成数组、多行合成键值对象。

| 任务 | 接在 `dao.selectFrom(Material.class, "m")` 后的写法 |
|---|---|
| 把名称和编码拼成对象 | `.jsonObjectSelect("item", "'name' value m.name", "'code' value m.code")` |
| 把两个值拼成数组 | `.jsonArraySelect("pair", "m.name", "m.code")` |
| 多行编码汇总为数组 | `.jsonArrayAggSelect("m.code", "codes")` |
| 按唯一 ID 汇总名称 | `.jsonObjectAggSelect("cast(m.id as String)", "m.name", "byId")` |

例如 1 号物料的对象投影为 `{"name":"blue","code":"x"}`。多行聚合时要使用稳定、唯一、非空的对象键。未约定数组排序时不依赖返回顺序。以上参数中的字段和函数片段由服务端固定，用户输入仍通过条件参数传入。

## 按 JSON 子字段统计

**U17 · 按城市分组，区分总记录数和有评分的记录数。** 保留没有评分的记录，平均分仅计算有分值的行。

```java
class CityStats {
    @GroupBy(value = "profile", jsonPath = "$.city") String city;
    @Count Long rowsInCity;
    @Count(value = "profile", jsonPath = "$.score") Long scored;
    @Sum(value = "profile", jsonPath = "$.score") BigDecimal total;
    @Avg(value = "profile", jsonPath = "$.score") Double average;
    @Min(value = "profile", jsonPath = "$.score") BigDecimal minimum;
    @Max(value = "profile", jsonPath = "$.score") BigDecimal maximum;
}

var page = dao.selectFrom(Material.class, "m")
        .appendByQueryObj(new CityStats())
        .jsonExists("profile", "$.city")
        .findPaging(CityStats.class, new SimplePaging().setRequireTotals(true));
```

| 城市 | 总行数 | 评分数 | 总分 | 平均 | 最低 | 最高 |
|---|---:|---:|---:|---:|---:|---:|
| 广州 | 2 | 2 | 20 | 10 | 7.5 | 12.5 |
| 上海 | 2 | 1 | 30 | 30 | 30 | 30 |

分页总数为 2 个城市。SUM 和 AVG 读取数值，MIN 和 MAX 按结果属性的声明类型选择数值或文本比较。数值路径在 Hibernate 查询中使用 `BigDecimal(38,12)`，超过 12 位小数或 26 位整数的业务需单独验证精度和范围。路径必须定位到单值，不要拿数组通配路径直接求和。只统计某种状态时，仍可在该指标上使用 [whenExpr](#条件报表)。

### 和其他查询条件组合

**多表筛选。** 假设物料 m 已关联负责人 u，二者都有 profile。复用[多表明细](#多表明细)的关联声明，把目标别名写在每个操作上。要保留没有负责人的物料时，先确定条件应放在 ON 还是 WHERE，WHERE 中要求 u 的城市匹配会排除没有负责人的行。

```java
@Eq(value = "profile", domain = "m", jsonPath = "$.city")
String materialCity;

@Eq(value = "profile", domain = "u", jsonPath = "$.city")
String ownerCity;

@Select(value = "profile", domain = "u", jsonPath = "$.address.district")
String ownerDistrict;
```

**动态条件和指标。** 临时给已有查询补一个条件，用 `.appendByQueryObj(req).jsonGte("profile", "$.score", minScore)`。只想改变某个统计指标的范围时，把条件放在该指标内。例如下面只汇总启用物料的评分，未启用物料仍参与同一张报表的普通计数。

```java
@Count Long totalRows;

@Sum(value = "profile", jsonPath = "$.score", whenExpr = "m.enabled = true")
BigDecimal enabledScore;
```

**按评分排序。** 在 Hibernate 查询中把评分作为数值提取，再用 id 处理同分记录。按文本排序时，12 和 7 的顺序可能与数值排序不同。

```java
String score = JsonExprSupport.jsonValueExpr("m.profile", "$.score", "returning BigDecimal(38,12)");
var ranked = dao.selectFrom(Material.class, "m")
        .jsonExists("profile", "$.score")
        .orderByStatement(OrderBy.Type.Desc, score)
        .orderByAsc("id")
        .limit(0, 20)
        .find(Material.class);
```

**子查询。** 例如只查有 VIP 物料的制作组织。这里的 Organization 和 Material 沿用上面的测试实体。子查询用明确的关联键和租户条件，`tag` 来自 DAO 上下文。参数类型为字符串，不用自行添加 JSON 引号。

```java
String member = JsonExprSupport.jsonArrayContainsExpr("m.profile", "$.tags[*]", ":tag", false);
var organizations = dao.selectFrom(Organization.class, "g")
        .setContext(Map.of("tag", "VIP"))
        .exists("select m.id from " + Material.class.getName()
                + " m where m.prodOrg = g.code and m.tenant = g.tenant and " + member)
        .find(Organization.class);
```

以上是组合示例，`JsonExprSupport` 位于 `com.levin.commons.dao.support`。它生成表达式片段。需要把数组展开成行时可参考 `jsonTableExpr`，其他数据库专有函数可参考 `jsonFunctionExpr`。这些片段的列定义、函数名和路径应由服务端控制，是否可执行取决于具体 Hibernate 与数据库版本。

## 修改 JSON 并检查版本

**U18 · 只修改指定路径。** 下面一次更新城市、启用状态和评分。传普通 Java 值即可，框架按值的类型绑定。字符串 `"123"` 仍是字符串，布尔值 false 仍是布尔值。

```java
@TargetOption(entityClass = Material.class, alias = "m")
class Patch {
    @Eq(require = true) Long id;
    @Update(value = "profile", jsonPath = "$.city") String city;
    @Update(value = "profile", jsonPath = "$.active") Boolean active;
    @Update(value = "profile", jsonPath = "$.score") BigDecimal score;
}

Patch patch = new Patch();
patch.id = 1L;
patch.city = "广州";
patch.active = false;
patch.score = new BigDecimal("8.25");
dao.uniqueUpdateByQueryObj(patch);
```

同列三个操作合成一次赋值，保留原有 tags 和 note。默认空字段不会参与更新。需要明确写空值时按下表选择，局部更新以已有 JSON 文档和父路径为前提。

| 目标 | 操作 |
|---|---|
| 保留键并设为 JSON null | `jsonSet("profile", "$.note", null)` |
| 删除键 | `jsonRemove("profile", "$.note")` |
| 清空为数组或对象 | `jsonSet("profile", "$.tags", List.of())` 或 `jsonSet("profile", "$.settings", Map.of())` |
| 整列置 SQL NULL | `setNull("profile")` |

沿用 [U12 的乐观锁请求](#乐观锁与增量更新)，在同一条 UPDATE 中记入 JSON 事件。

```java
int changed = dao.updateTo(Purchase.class, "o")
        .appendByQueryObj(change)
        .jsonArrayAppend("events", Map.of("attempt", 1))
        .update();
```

以金额 20、版本 7 为起点，第一次增加 5.25 后版本为 8，事件数组只有一个对象。再提交版本 7，影响行数为 0，金额和事件均不变。更新路径必须明确，`$.tags[*]` 这类多值路径会在构建时拒绝。

**4.4 迁移提示。** 6.0 分支已在 PostgreSQL 上验证以上行为。通用 JSON 投影优先返回标量，依赖额外引号的旧代码应移除重复解码。普通字符串写入路径时不会被当成已编码文档；要保存对象或数组请传 Map、DTO 或 List。其他方言按实际 Hibernate 支持验证。

### 局部修改怎么选

假定每一行都从同一个 profile 开始，内容为 `{"city":"广州","tags":["VIP"]}`。表中省略了开头的 `dao.updateTo(Material.class)` 和结尾的 `.eq("id", id).uniqueUpdate()`。

| 想做什么 | 调用片段 | 预期变化 |
|---|---|---|
| 城市有值就改，没有就添加 | `.jsonSet("profile", "$.city", "上海")` | city 变为上海 |
| 只给缺少城市的文档补默认值 | `.jsonInsert("profile", "$.city", "上海")` | 已有 city，保留广州 |
| 只在已经有备注时替换 | `.jsonReplace("profile", "$.note", "已复核")` | 没有 note，不新增 |
| 新增一个嵌套对象 | `.jsonSet("profile", "$.address", Map.of("district", "天河区"))` | address 是对象 |
| 替换整份标签列表 | `.jsonSet("profile", "$.tags", List.of("A","B"))` | 原 VIP 被替换 |
| 只修改第一个标签 | `.jsonSet("profile", "$.tags[0]", "A")` | 原位置变为 A |
| 只有用户明确提交才修改 | `.jsonSet(submitted, "profile", "$.city", city)` | submitted 为 false 时不加入这项赋值 |

**同一请求连续修改多个位置。** 先创建 address，再写 address.district，最后删除旧字段。每一步都读取上一步的结果，框架对 profile 生成一次赋值。

```java
dao.updateTo(Material.class)
        .jsonInsert("profile", "$.address", Map.of())
        .jsonSet("profile", "$.address.district", "天河区")
        .jsonRemove("profile", "$.oldDistrict")
        .eq("id", id)
        .uniqueUpdate();
```

以上假设 profile 是已存在的对象，address 缺失或已经是对象。若整列是 SQL NULL，先在创建时初始化为 `{}`，或在独立更新中显式写入初始文档。不要在同一语句里同时整列赋值和局部改写。仅在输入全部可信且确实要替换完整文档时才采用整列写入。若所有赋值都被跳过，应在调用更新前返回或报告没有修改内容。

### 合并对象和删除键

有多个对象属性要一起变更时，可用 `jsonMergePatch`。例如原文档是 `{"city":"广州","settings":{"sms":true,"mail":true},"tags":["A"]}`。

```java
Map<String, Object> patch = new LinkedHashMap<>();
patch.put("settings", Map.of("sms", false));
patch.put("tags", List.of("B", "C"));
patch.put("city", null);
dao.updateTo(Material.class).jsonMergePatch("profile", patch)
        .eq("id", id).uniqueUpdate();
```

按 RFC 7396，补丁中的对象递归合并，数组整体替换，null 表示删除键。预期得到 `{"settings":{"sms":false,"mail":true},"tags":["B","C"]}`。上例用可存 null 的 Map。如果序列化配置会丢弃 null 项，或只需明确删除一个键，直接使用 `jsonRemove` 更稳妥。要保留键并写 JSON null 时使用 `jsonSet`。

```java
dao.updateTo(Material.class)
        .jsonRemove("profile", "$.city")
        .jsonRemove("profile", "$.settings.mail")
        .eq("id", id).uniqueUpdate();
```

也有 `jsonRemove("profile", "$.city", "$.settings.mail")` 多路径重载，需核对底层函数是否接受多个路径。删除数组元素时下标会移动，按原位置删除多项应从较大的下标开始。

### 修改数组

**追加一个事件对象。** Purchase.events 是根数组。DTO 写法适合固定的业务动作。以下仅演示追加，有并发冲突要求时一并加入 [U12 的旧版本条件](#乐观锁与增量更新)。

```java
@TargetOption(entityClass = Purchase.class, alias = "o")
class AppendEvent {
    @Eq(require = true) Long id;
    @Update(value = "events", incrementMode = true, require = true)
    Map<String, Object> event;
}

AppendEvent req = new AppendEvent();
req.id = 1L;
req.event = Map.of("action", "PAID", "step", 1);
dao.uniqueUpdateByQueryObj(req);
```

| 改动位置 | 链式写法 | 结果 |
|---|---|---|
| 根数组尾部 | `.jsonArrayAppend("events", Map.of("step", 2))` | 在尾部加入一个对象 |
| 根数组首位 | `.jsonArrayInsert("events", "$[0]", Map.of("step", 0))` | 新元素插入首位，原元素后移 |
| 嵌套数组 | `.jsonArrayAppend("profile", "$.events", Map.of("step", 2))` | 在已存在的 events 数组尾部追加 |
| 数组里某个对象的属性 | `.jsonSet("events", "$[0].action", "DONE")` | 修改第一项，其他元素不变 |

追加时指向数组本身，插入时指向具体下标。不要写 `$[*]`。传一个 Map 或 DTO 代表一个事件，传 List 给追加方法会展开成员，想把 List 存成一个完整数组时用 jsonSet。根数组为空列时框架使用空数组参与追加，不能据此推断嵌套父对象会自动创建。

### 按 JSON 条件写入

**根据子字段修改普通列。** 下面只停用指定物料，且要求 profile.active 为布尔值 false。缺少该键或值为字符串 "false" 时不能当成同一个业务状态。

```java
boolean changed = dao.updateTo(Material.class)
        .set("enabled", false)
        .eq("id", id)
        .jsonEq("profile", "$.active", false)
        .singleUpdate();
```

**区分删除键和删除记录。** 只移除文档内的键使用 jsonRemove。确实要删除整条草稿记录时，才使用下面的入口，并保留主键和数据范围限制。

```java
boolean removed = dao.deleteFrom(Material.class)
        .eq("id", id)
        .jsonEq("profile", "$.state", "DRAFT")
        .singleDelete();
```

**数组用于数据权限时**，普通 jsonContains 只能证明有一个成员匹配。若业务规定所有已存成员都必须获准，请使用[受信 JSON 字符串列表范围](../manual.md#受信的枚举记录范围mandatorycondition)的专用策略。该能力要求显式标记的 JSON 列和受信提供器，不能直接套用到任意嵌套数组。字段可见性还需由接入层处理。

### JSON 排查与验证

| 现象 | 先检查什么 |
|---|---|
| 收不到预计的筛选条件 | 输入是否为空、condition 是否启用、是否使用了错误的 domain 或字段名 |
| VIP 同时命中 VIP_PLUS | 是否对整段 JSON 用了 LIKE。改用带 `[*]` 的元素匹配 |
| 看得见某个值却匹配不到 | 检查真实类型是数字、布尔还是字符串，检查是否多包了一层 JSON 引号 |
| 返回值是带转义的对象字符串 | 写入时是否提前序列化。传 Map、DTO 或 List，并区分标量与文档投影 |
| 执行了更新但路径没有变化 | 检查原列、父路径、数组下标和 insert / replace 的适用条件。命中行数不等于键一定变化 |
| 评分平均值异常 | 核对参与统计的是总行数还是非空评分数，检查路径对应的数值类型及精度 |
| 路径被拒绝 | 使用以 `$` 开始的路径，避免单引号。局部写入和标量统计不接受通配、范围、过滤或递归多值路径 |
| 换数据库后函数报错 | 先核对实际 JSON 列映射、Hibernate JSON 函数开关和方言，再运行该库的最小用例 |

**验证范围。** [GuideJsonTest](../simple-dao-examples/src/test/java/com/levin/commons/baseline/GuideJsonTest.java) 覆盖 U16～U18，包含类型、聚合、分页、版本冲突和空值。[DaoJsonExamplesTest](../simple-dao-examples/src/test/java/com/levin/commons/dao/DaoJsonExamplesTest.java) 覆盖 PostgreSQL 的 JSON 查询、投影、构造、更新及重载。[GuideAdvancedBaselineTest](../simple-dao-examples/src/test/java/com/levin/commons/baseline/GuideAdvancedBaselineTest.java) 覆盖版本条件下追加事件。[MandatoryScopeExamplesTest](../simple-dao-examples/src/test/java/com/levin/commons/dao/MandatoryScopeExamplesTest.java) 覆盖受信数组范围。多表、排序、子查询、补丁删除和嵌套数组等组合示例用于说明写法，未逐项在所有方言上验证。

## 运行手册基准测试

在仓库根目录执行 `mvn -v` 确认 Maven 使用 JDK 25 或更高版本。需要可连接的 PostgreSQL 测试库，沿用 examples 的 dev 数据源配置。连接账号需能创建临时表，数据库需支持项目使用的 JSON 函数。无需预先准备物料或订单数据。

```bash
mvn -pl simple-dao-examples -am '-Dtest=Guide*Test' -Dsurefire.failIfNoSpecifiedTests=false test -P '!01-跳过测试'
```

只测乐观锁时使用 `'-Dtest=Guide*Test#u12_*'`。只测条件报表时使用 `'-Dtest=GuideBaselineTest#u07_*'`。只测 JSON 专项用 `-Dtest=GuideJsonTest`。只测名称或 ID 多值查询用 `'-Dtest=GuideBaselineTest#u01_nameOrId*'`。完整运行共 47 项，基础 23 项、进阶 13 项、JSON 10 项、双事务并发 1 项。前三套使用 PostgreSQL 单连接临时表，并发用例使用独立 H2 数据库的两个连接。日志回滚用例会有意触发非空约束错误，测试会核对 PostgreSQL 错误码 23502，并在新事务中检查结果。

[JSON 测试](../simple-dao-examples/src/test/java/com/levin/commons/baseline/GuideJsonTest.java) · [基础测试](../simple-dao-examples/src/test/java/com/levin/commons/baseline/GuideBaselineTest.java) · [进阶测试](../simple-dao-examples/src/test/java/com/levin/commons/baseline/GuideAdvancedBaselineTest.java) · [并发测试](../simple-dao-examples/src/test/java/com/levin/commons/baseline/GuideOptimisticLockTest.java) · [固定数据](../simple-dao-examples/src/test/resources/guide6/fixtures.sql)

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
| @CtxVar、setContext、线程与全局变量 | 请求级值显式传递，取消默认线程回退 | 检查同名覆盖、forceOverride 和严格作用域，跨对象可明确读主请求 |
| safeMode、disableSafeMode、负数限制 | 普通查询有界，明确选择单条或批量写入 | 盘点维护脚本和历史导出入口，强制数据范围始终有效 |
| 生成请求父类及子类 | 先更新生成规则，再生成、编译并对照范围 | 禁止手改生成文件，保留 4.4 产物作对照 |

旧写法中的裸 OR 和新局部 OR 同名，单靠编译无法发现跨字段语义变化。升级前必须据旧版源码、父类与实际条件树做清单，未确认归属的范围条件不得自动迁移。
