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
| 用同一个值比对旧数据并更新 JSON | [按条件更新](#按条件更新) |
| 忽略大小写、分段显示或转换比较值 | [字段与参数表达式](#字段与参数表达式) |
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

**U6 · 需求**  查询时忽略首尾空格和大小写，展示时按分数分级，比较金额时按会员身份调整阈值。下面三个字段分别独立使用。

```java
@Eq(value = "name", fieldExpr = "LOWER(TRIM($$))", paramExpr = "LOWER(TRIM($$))")
String name;

@Select(value = "score", fieldCases = @Case(value = {
    @Case.Branch(when = "$$ >= 90", then = "'优秀'"),
    @Case.Branch(when = "$$ >= 60", then = "'及格'")
}, elseExpr = "'不及格'"))
String level;

@Gt(value = "amount", paramCases = @Case(
    value = @Case.Branch(when = "o.vip = true", then = "$$ * 0.8"),
    elseExpr = "$$"))
BigDecimal threshold;
```

在 fieldExpr 中，`$$` 代表当前列。在 paramExpr 和 paramCases 中，它代表当前输入值。第一例输入 `" Ana "` 可匹配 `"ana"`。第二例 90 分显示优秀，60 分显示及格。第三例输入 100 时，会员金额要大于 80，其他人要大于 100。CASE 按分支书写顺序取第一个命中项。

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
| fieldFuncs、paramFuncs | fieldExpr、paramExpr 引用 $$ | 动态 Func.condition 逐例审查，不能丢弃启用条件 |
| Case.When、whenOptions | Case.Branch、value | 简单 CASE 显式写 column="$$"，搜索 CASE 留空 |
| 生成请求父类及子类 | 先更新生成规则，再生成、编译并对照范围 | 禁止手改生成文件，保留 4.4 产物作对照 |

旧写法中的裸 OR 和新局部 OR 同名，单靠编译无法发现跨字段语义变化。升级前必须据旧版源码、父类与实际条件树做清单，未确认归属的范围条件不得自动迁移。
