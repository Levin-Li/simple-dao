# 6.0 功能测试设计

每行用例都是后续自动化测试的输入和判定依据。当前只校验设计与参考 SQL，未实现的 6.0 用例不能标成已通过。对应[用户手册](../../../docs/simple-dao-6-guide.md)、[分组契约](specs/logic-groups/spec.md)、[统一操作](specs/operation-model/spec.md)及[聚合契约](specs/conditional-aggregation/spec.md)。

## 固定数据与参考查询

在隔离的测试连接内按顺序执行，每次从空库开始。enabled 以 1、0 表示真假，实体映射测试改用布尔列。业务测试固定租户 T1，除非用例另有说明。SQL 中归属与值显式给出，避免以被测引擎产生的语句作为自身答案。

```sql
CREATE TEMP TABLE material (
  id integer primary key, tenant text, enabled integer, name text, code text,
  prod_org text, prod_user text, sales_org text, sales_user text, creator text
);
INSERT INTO material VALUES
 (1,'T1',1,'blue','x','A','U','B','V','V'),
 (2,'T1',1,'x','blue-2','B','V','A','U','V'),
 (3,'T1',1,'x','x','A','V','B','U','V'),
 (4,'T1',1,'blue','x','B','V','B','V','U'),
 (5,'T1',0,'blue','x','A','U','B','V','V'),
 (6,'T1',1,'x','blue-6','A','V','B','V','V'),
 (7,'T2',1,'blue','x','A','U','A','U','U'),
 (8,'T1',1,NULL,NULL,NULL,NULL,NULL,NULL,NULL);

-- U1
SELECT id FROM material WHERE tenant='T1' AND enabled=1
 AND (name LIKE '%blue%' OR code LIKE '%blue%') ORDER BY id;
-- U2
SELECT id FROM material WHERE tenant='T1' AND enabled=1
 AND ((prod_org IN ('A') AND prod_user='U')
 OR (sales_org IN ('A') AND sales_user='U') OR creator='U') ORDER BY id;
-- U3 开启局部组
SELECT id FROM material WHERE tenant='T1' AND enabled=1
 AND (prod_user='U' OR sales_user='U') AND (creator='U' OR prod_org IN ('A')) ORDER BY id;
-- U3 关闭局部组
SELECT id FROM material WHERE tenant='T1' AND enabled=1
 AND (creator='U' OR prod_org IN ('A')) ORDER BY id;
-- U4
SELECT id FROM material WHERE tenant='T1' AND enabled=1
 AND (prod_user='U' OR sales_user='U') ORDER BY id;
```

```sql
CREATE TEMP TABLE orders (id integer, tenant text, org text, status text, amount integer, deleted integer);
INSERT INTO orders VALUES
 (1,'T1','A','PAID',20,0),(2,'T1','A','DONE',120,0),
 (3,'T1','A','DONE',80,0),(4,'T1','A','PAID',40,1),
 (5,'T1','B','DONE',100,0),(6,'T1','B','VOID',50,0),
 (7,'T1','C','PAID',NULL,0),(8,'T1','C','PAID',30,0),
 (9,'T2','A','PAID',999,0);
WITH marked AS (
 SELECT *, deleted=0 AND (status='PAID' OR (status='DONE' AND amount>100)) AS hit
 FROM orders WHERE tenant='T1'
)
SELECT org, COUNT(*), COUNT(CASE WHEN hit THEN 1 END),
 COUNT(CASE WHEN hit THEN amount END), SUM(CASE WHEN hit THEN amount ELSE 0 END),
 AVG(CASE WHEN hit THEN amount END), MIN(CASE WHEN hit THEN amount END),
 MAX(CASE WHEN hit THEN amount END)
FROM marked GROUP BY org ORDER BY org;
```

| 组 | 总行数 | 命中行数 | 命中非空金额数 | SUM | AVG | MIN | MAX |
|---|---:|---:|---:|---:|---:|---:|---:|
| A | 4 | 2 | 2 | 140 | 70 | 20 | 120 |
| B | 2 | 0 | 0 | 0 | NULL | NULL | NULL |
| C | 2 | 2 | 1 | 30 | 30 | 30 | 30 |

deleted 在此是普通业务标记，仅参与指标判断。测试实体不要附加自动逻辑删除。真实数据库按数值比较，另断言 DTO 的声明类型。

## 逻辑组回归矩阵

| 编号 | 输入及动作 | 预期 |
|---|---|---|
| L01 | U1，交换字段，加入无关 Ignore | 均为 1、2、4、6。keyword 为空得到 1、2、3、4、6、8 |
| L02 | U2，打乱三个组的声明顺序与成员顺序，分别交换父类与子类中定义和引用的位置 | 均为 1、2、4。不得命中 3、5、7 |
| L03 | U2，orgIds 为空，userId=U | 两个配对子组均退化为假，只剩 4，无组织参数 |
| L04 | U2，orgIds=[A,B]，userId 缺失 | 每个 IN 只算一个，两个子组均不足，结果为空，兜底不绑定被替换的值 |
| L05 | U3，开关 true / false | 分别为 1、3 和 1、3、4、6。creator 条件只出现一次 |
| L06 | U4，分别用嵌套 DTO、Java 和混合方式，按 id 每页 2 条 | 第 1 页 1、2，第 2 页 3，总数 3，回调每次分页执行一次 |
| L07 | U1，局部 OR 取反，关键字 blue | 仅 3。第 8 行的 NULL 比较为未知，不能按 Java 布尔取反 |
| L08 | U1，局部组停用，最少 1 项且兜底恒假 | 不执行兜底，返回所有 T1 已启用行。若改为启用但关键字为空则返回空集 |
| L09 | 局部 OR 两个条件都成立后加入父组，父组要求两项 | 只算一棵子树。无兜底时报错，有兜底则替换并清空组参数 |
| L10 | 子组有效、空、停用、触发兜底，逐个代入父组 | 分别贡献 1、0、0、1。独立恒假条件贡献 0 但仍参与 SQL |
| L11 | 启用组内 require=true 缺值，或 not=true 组不足且 unless 为 1=2 | 前者抛错，后者仍恒假。不得因取反匹配全部 |
| L12 | 两个顶层 DTO 分别定义和引用一个组，两种追加顺序，再用两个嵌套 DTO 定义同名本地组 | 顶层正确关联，嵌套组互不吸收成员。另一构建器引用前一组时报错 |
| L13 | 对 U2 各执行列表、COUNT、更新标记和删除，每项独立回滚 | 读取与写入目标均为 1、2、4，总数 3。重复生成不累加参数 |
| L14 | 128 次并发交替 T1、T2，U2 输入不变，混入严格作用域 | T1 仅 1、2、4，T2 仅 7。严格作用域看不到环境变量或 Bean |
| L15 | 按先取参数、先取语句两种顺序生成 U3，再改变请求构建下一次查询 | 逐项对照占位符类型、顺序、数量和实际值。上次快照不随本次请求变化 |

## 负例与其他能力

以下错误分别构造独立 DTO。必须在发出 SQL 前失败，断言错误位置、原因和相关组名，不能只检查异常类型。

| 编号 | 独立测试输入 | 预期 |
|---|---|---|
| N01 | 类缺 name、类写 group、字段写 name 或 parent、同字段重复 AND 或 AND 与 OR 并存 | 逐个报告非法声明位置 |
| N02 | 父子类重复组、同名异操作、目标缺失、父组缺失、自环、三节点环 | 报冲突或完整引用链，停用组仍校验 |
| N03 | 负 minConditions、unless 带占位符、跨 WHERE/HAVING 引用、回调向受保护组追加 | 拒绝配置或扩展 |
| N04 | when 和 whenExpr 同时有效、多个根、显式空组、多个参数来源、缺少引用、重复输出别名 | 拒绝执行，指出对应指标或条件 |
| N05 | 旧版 END、autoClose、DaoLogicGroup、Func 以及旧裸 OR | 前四项迁移扫描报出位置。裸 OR 即使能编译，也必须比对原分组边界 |

| 编号 | 场景 | 判定 |
|---|---|---|
| A01 | 固定订单，旧 whenExpr、新结构化条件和 Lambda | 三种结果均等于上表。关闭其中一项指标不改变其他指标 |
| A02 | 反向 Or → And2 → Or3，A OR (B AND NOT (C OR D)) | 枚举 16 种组合，命中 9 种。逐行比较，不能只对总数 |
| A03 | 按组升序，HAVING 条件总和 >= 30，每页 1 条 | A、C 各一页，总数 2，最后一页 hasMore 为 false，COUNT 不带排序参数 |
| A04 | U6，score=90、60、59，比较阈值 100，后接独立参数 7 | 分别优秀、及格、不及格。两个参数引用均为 100，后续值为 7 |
| A05 | 同字段两个 Sum 分别统计 PAID 和 DONE，A 组，不限制 deleted | 60 和 200，两个别名独立映射 |
| W01 | U5，T1 两行旧名 Ana、Bo，T2 一行 Ana，逐个指定三条记录的主键，输入均为 Ana | 更新行数依次为 1、0、0。保留其余路径，SET 与旧名比较均绑定 Ana |
| W02 | 同列连续写入数字、字符串、空对象、空数组、JSON null，再删除键及整列置空 | 数据库回读实际类型，分别验证键不存在和 SQL NULL，单次局部更新仅一次赋值 |
| W03 | 1001 条每批 500，第二批制造失败，另测单事务及空输入 | 正常分批 500、500、1。失败时独立提交保留 500 条，单事务回滚为 0，空输入不调用创建 |
| P01 | 集合抓取，空页、501 个不同 ID、连接产生重复 ID | 空页 1 条查询，501 个 ID 需 3 条，不含 COUNT。重复 ID 保留顺序与完整集合 |
| G01 | 生成带父类和组织权限组的 Query、Update、Delete、Id 请求并编译 | 新源码无旧逻辑注解。对照 U2 各入口的目标集合及缺失范围行为 |

## 复用现有测试

- L01～L15 和 N01～N03 对照 `DaoLogicGroupRuntimeTest`、`NamedLogicGroupTest`、`DetachedLogicGroupTest`、`DetachedLogicGroupEndTest`、`DaoLogicGroupJpaTest`。旧 END 的用例迁移后断言等价结果，不要求旧语法可编译。
- A01～A05 对照 `DaoQueryExamplesTest` 和 `ExprUtilsTest`。W01～W03 对照 `DaoJsonExamplesTest`、`BatchCreateTest`。P01 对照 `CollectionFetchPaginationTest`。G01 对照 `DaoLogicGroupCodegenTest`、`GeneratedScopeJpaExecutionTest`。
- 每项记录旧版结果、参考答案、新版结果和差异原因。新增语法标记为无旧语法，仍用等价查询对照。故意变化单独说明，不能以旧版输出自动覆盖参考答案。
