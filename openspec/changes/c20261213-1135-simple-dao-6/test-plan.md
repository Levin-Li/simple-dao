# 6.0 功能测试设计

每行用例都是自动化测试的输入和判定依据。对应[用户手册](../../../docs/simple-dao-6-guide.md)、[分组契约](specs/logic-groups/spec.md)、[统一操作](specs/operation-model/spec.md)及[聚合契约](specs/conditional-aggregation/spec.md)。

## 手册可执行基线

2026-12-13 以 14d143e5 为对照建立 34 项基线。2026-12-15 在 6.0.0 分支补齐 JSON 路径行为并扩展[手册基准测试](../../../docs/simple-dao-6-guide.md#运行手册基准测试)，44 项通过，零失败、零跳过。2026-12-17 增加 3 项 U1 名称或 ID 多值查询基准，合计 47 项。以下编号表示手册场景覆盖，不代表 52 条功能矩阵、7 项真人走查或性能基准全部完成。

| 手册 | 方法前缀 | 实际验证及迁移边界 |
|---|---|---|
| U1 | u01 | 从名称查找到双列搜索、false 与 null、两页明细和准确末页。当前使用 autoClose |
| [U1 多个名称或ID模糊匹配](../../../docs/simple-dao-6-guide.md#多个名称或id模糊匹配) | u01_nameOrId | Long 分页总数、重复命中、空列表及 null；Integer 片段与前导零；String 字母数字片段。启用与租户条件始终生效。手写请求对照 4.3.0 的 ce29a035，沿用 autoClose，未验证 6.0 模板生成 |
| U2 | u02 | 多组权限、空组织和空人员，列表、总数、更新、删除均只命中 1、2、4。当前使用 DaoLogicGroup |
| U3 | u03 | 关闭局部搜索后，独立 creator 条件仍生效。单成员 match 的 AND 已按等价根条件展开 |
| U4 | u04 | 嵌套请求与编程式 OR 的命中集合一致。4.4 需显式标记嵌套 TargetOption，回调用 end 闭合 |
| U5 | u05 | 6.0 直接执行同一字段的 Update 与 Eq，核对修改行数、其他键和租户。旧版用 jsonSet 绕开字符串误绑定 |
| U6 | u06 | 旧 Func 对称转换，Hibernate 的 trim 参数先 cast 为 String。旧 Case 验证 90、60、59，绑定片段验证同一阈值用两次。6.0 需改用原表达式常量与 Branch |
| U7 | u07 | 五类聚合、非空计数、零命中、HAVING 和分页。结构化三层 When 仍待新版对照 |
| U8 | u08 | setContext 与 CtxVar(forceOverride=false) 临时覆盖，依次得到 720、600、720，关闭指标后只查总数。待替换为 withCtxVar 和主请求引用 |
| U9 | u09 | 有界查询、无定位写入拒绝、单条基数。100 条提交与 101 条回滚用外层事务模拟上限，不代表 maxAffected 已实现 |
| U10 | u10 | 附加 DTO、回调配对、分页和请求复用。向 search 组追加成员使用带 group 的附加对象，尚未验证新的 group 回调接口 |
| U11 | u11 | Spring 声明式和模板式事务、版本冲突、主动回滚、日志失败及删除回滚。用真实数据库约束制造写入失败 |
| U12 | u12 | 旧版本及状态比较、金额与版本同步增量、跨租户拒绝、缺值失败、负增量、NULL 起算及回滚、字符串和 JSON 条件追加。H2 独立双事务竞争 |
| U13 | u13 | INNER JOIN、同名主键投影、从表筛选、跨租户同编码及分页总数 |
| U14 | u14 | LEFT JOIN、空组织、COUNT 子表主键、条件 SUM、AVG、MIN、MAX、HAVING、聚合排序与分页计数 |
| U15 | u15 | 计算型 CtxVar、动态 domain、命名与位置绑定、受信列名、字段标记、当前字段名和值、旧版线程与全局变量及严格作用域。6.0 默认不查线程的规则另按 V04 验收 |
| U16 | u16 | 嵌套字段与数组成员筛选、数值及布尔类型比较、字符串去除额外引号、对象和数组投影、分页总数 |
| U17 | u17 | 按城市分组，COUNT、SUM、AVG、MIN、MAX，区分缺失值，混合列映射及四位小数 |
| U18 | u18 | 注解多路径写入、特殊字符串、空容器及空值、拒绝多值路径，版本冲突时金额与事件一起保持不变 |

U7 的 PostgreSQL 观察值如下。入参为 T1 和 BigDecimal 阈值 100，每次请求总数的分页执行一条分组 SELECT 和一条派生 COUNT，不含准备数据。结果与下方 A、B、C 三行一致。HAVING 门槛 30 时按 org 升序分两页返回 A、C。SQL 次数取自本次 Hibernate 日志，尚未作为性能断言。

PostgreSQL 用例在单连接上重建本会话的临时表，关闭自动建表，测试后恢复原强制范围提供器。直接回读数据库用于核对 DAO 可见范围之外的行未被修改。事务用例不依赖测试框架统一回滚。

### 增量竞争与已知差异

1. PostgreSQL 从金额 20、revision 7 开始。首笔 +5.25 命中后为 25.25、8，重放旧版本时 single 返回 false、unique 抛异常。使用版本 8 扣 2.75 后为 22.50、9。错误租户、状态、主键、版本、空增量均不能单独推进版本。
2. 并发基准不共用 PostgreSQL 临时连接。H2 两个独立事务在读到版本 7 后通过屏障同时提交不同增量。断言返回值恰好一真一假，最终金额必须对应获胜请求且版本为 8。该验证使用显式版本条件，不代表已验证 JPA 自动版本或悲观锁。
3. H2 默认空值转零路径曾观察到 20.00 + 5.25 得到 25.00。非空金额请求显式使用 convertNullValueForIncrementMode=false，未放宽小数精度断言。默认 NULL 转零另在 PostgreSQL 回读验证。保留 H2 默认小数精度为未解决的运行时差异，不能据此宣称跨方言等价。
4. 新增组织基准在 T1 下放入 A、B、C、D，T2 重复 A，按编码和租户同时关联。A 的已支付金额为 60，包含业务标记 deleted 的 40；D 没有订单，子表计数为 0。HAVING 至少 2 单后共 3 组，分页依次为 Alpha、Beta 和 Gamma。

## 易用性走查

先把[手册](../../../docs/simple-dao-6-guide.md)交给未参与设计的 Java 开发者，只给任务和示例数据，不解释内部模型。记录第一次选择的入口、是否需要额外提示、误读的名称和实际预测结果。下面是手册评审任务，独立于 52 条功能用例，当前未做真人试用。

| 用户任务 | 完成标准 | 功能对照 |
|---|---|---|
| 查询已启用且名称包含 blue 的物料，再支持编码 | 初次只用 DTO 和一次调用得到 1、4；只改 keyword 上的注解得到 1、2、4、6 | L01 |
| 区分空值和 false | 保留名称包含 blue，enabled 分别传 false 和 null，预期为 5 和 1、4、5 | L01 |
| 给制作页加组织及编号筛选，不影响普通页 | 找到附加 DTO 入口，不修改基础请求或把过滤放到内存，得到 6 | X01 |
| 向搜索 OR 追加 id=6 | 能说明为何根部追加结果为空，组内追加多一条 | X03 |
| 统计达标金额又保留全部订单数 | 能选择 whenExpr，预测 A 组 4 单、140 元，B 组保留 | A01 |
| 只为本次报表改门槛 | 能找到 withCtxVar，预测下一次恢复原请求值 | V02 |
| 确认订单并记录日志 | 能选择恰好一条的更新入口，知道日志失败时应一起回滚 | S03、T03 |

若完成常用任务需要先看架构文档、了解反射顺序或手写 SQL，先修改示例或简化 API，再安排同一任务复测。遇到多个可行入口时，手册只把最少步骤的正确写法放在前面。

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

## U8 与 U9 的评审用例

下列用例描述拟议的外部行为。兼容性对照分别查阅 4.4 手册第 6、18 章和实际测试。尤其要区分查询构建器的安全开关、JPA 的返回条数检查以及写入的实际影响行数。

V04 身份作用域集成验收（待实现）：JDK 25 不启用预览，用 T1 身份执行分页，核对提供器调用一次。进入 T2 后抛异常，下一次操作恢复 T1。退出后受保护操作拒绝执行。分别验证普通线程池不继承和受信任务入口显式绑定，禁止普通变量覆盖身份。

V04 新引擎补测（待实现）：在线程池中预置同名旧值，先显式传 500，再复用线程执行缺少必需门槛的查询，分别覆盖首笔成功和异常退出。第二笔均应报缺值。换线程显式传 500 应得到 600，列表和计数只使用本次授权范围。旧版 U15 验证原有行为，不作为新引擎默认读取线程的要求。

| 编号 | 场景 | 预期 |
|---|---|---|
| V01 | U8 三笔 80、120、600，独立调用分别传入 100 和 500 | 总数均为 3，金额为 720 和 600。第三次未传值不继承前值 |
| V02 | 主请求 threshold=100 导出 minAmount，本次显式设为 500 | 金额 600，原对象仍为 100。下一次只导出得到 720 |
| V03 | 主请求、嵌套对象、结果对象含同名开关，另加分页和回调 | _query 固定指向主请求，_this 跟随当前实例。无实例时不回退到其他请求 |
| V04 | showAmount 为 false 时缺门槛，再改为 true，分别缺值和显式 null | 关闭时只查总数，开启时均明确报错。显式 null 不从线程补值 |
| V05 | 同名注解导出、显式重复赋值、改写保留名、严格作用域 | 导出冲突报错，显式取最后值，保留名不可改，严格模式排除环境变量及 Bean |
| V06 | 同值分别通过 `@CtxVar`、`setContext`、`withCtxVar` 提供给列表与分组计数，再进入子查询 | 结果一致，子查询的局部值不回写。原表达式常量与字段取值变量分别按 U6 验证 |
| S01 | U9 当前租户 T1，无业务筛选，每页 20，只查总数或查列表 | 共 7 行，不含 id=7，纯计数不加载实体。越过配置上限或非正页大小时拒绝普通分页 |
| S02 | 更新或删除仅含强制范围、逻辑删除标记或恒真条件 | 业务定位缺失时拒绝。仅赋值、只传行数上限也拒绝 |
| S03 | 单条更新与删除分别构造 0、1、2 条命中 | single 为 false、true、异常；unique 为异常、成功、异常。失败后重新读取确认无部分修改 |
| S04 | 批量选中空列表、全 null、100 条和 101 条，有效上限 100 | 前两项拒绝，100 条成功，101 条全部回滚或执行前拒绝 |
| S05 | 预检查命中 100 条，另一事务在实际写入前使第 101 条匹配 | 若实际影响超限，必须回滚全部本次写入。并发测试记录隔离级别及实际可见行数 |
| S06 | 通过 DTO、临时上下文和回调伪造可信身份、放宽上限或改变目标归属 | 不能扩大原有范围，越界写入不得提交。确认同一构建器的计数和明细均不包含其他租户 |

## 扩展与事务

U10 使用物料固定数据。U11 每例重新创建 T1 的订单 42，初始状态 PENDING、版本 7、无操作日志。事务结束后从新事务读取，不使用原持久化上下文的缓存。

| 编号 | 操作 | 预期 |
|---|---|---|
| X01 | U10 基础请求、追加制作筛选、再单独使用原请求 | 分别命中 1、2、4、6 → 6 → 1、2、4、6，原请求无残留 |
| X02 | 追加 (A,U) 或 (B,V) 的回调，按 id 排序分页，再叠加制作筛选 | 首页 1、2，总数 3，次页 4。叠加后为空。缺少任一配对值时拒绝 |
| X03 | TwoInputs 分别在根部、search 内追加 id=6 | 根部为空，组内为 1、2、4、6，始终排除其他租户 |
| X04 | 相同条件分别经生成服务、DAO、计数、分页执行 | 明细与总数一致，分页回调只构建一次，主请求仍为 base，关闭总数不发 COUNT |
| X05 | 附加对象换实体、冲突别名或分页、传错回调类型、追加到未开放组 | 编译期或查询执行前明确拒绝，不能默默覆盖或忽略 |
| T01 | 声明式与编程式入口各自确认一次 | 两种方式均为 PAID、版本 8、恰好一条确认日志 |
| T02 | 传入过期版本 6，另测原状态已改变 | 更新 0 行，unique 抛出异常，不新增日志 |
| T03 | 更新后日志插入失败，异常向外传播 | 两种入口都恢复 PENDING、版本 7，日志为 0 条 |
| T04 | 模板内写入后显式 setRollbackOnly | 返回后无已提交修改，调用方不得收到成功结果 |
| T05 | singleDelete 限定主键与草稿，分测草稿、已支付及缺主键 | 草稿删除成功，已支付返回 false，缺主键报错。删除日志失败时整笔回滚 |

## 复用现有测试

- L01～L15 和 N01～N03 对照 `DaoLogicGroupRuntimeTest`、`NamedLogicGroupTest`、`DetachedLogicGroupTest`、`DetachedLogicGroupEndTest`、`DaoLogicGroupJpaTest`。旧 END 的用例迁移后断言等价结果，不要求旧语法可编译。
- A01～A05 对照 `DaoQueryExamplesTest` 和 `ExprUtilsTest`。W01～W03 对照 `DaoJsonExamplesTest`、`BatchCreateTest`。P01 对照 `CollectionFetchPaginationTest`。G01 对照 `DaoLogicGroupCodegenTest`、`GeneratedScopeJpaExecutionTest`。
- 每项记录旧版结果、参考答案、新版结果和差异原因。新增语法标记为无旧语法，仍用等价查询对照。故意变化单独说明，不能以旧版输出自动覆盖参考答案。
- V01～V06 对照 `DaoQueryExamplesTest.testCtxVarCaseStat` 及 `ExprUtilsTest` 的严格作用域测试。S01～S06 对照 `MandatoryConditionTest`、`MandatoryScopeExamplesTest`、`SingleUpdatePrecheckTest` 和 `SingleDeletePrecheckTest`。
