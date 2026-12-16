# 6.0 基准与交付判定

## 对照版本

基线固定为 `14d143e5990b984a6daa0c8efc1c4c64ec914c05`。6.0 记录实际候选提交，不用移动中的分支名作对照。先确认[功能矩阵](test-plan.md)的结果，再比较成本。下列次数和容差为建议的首轮测量协议，尚无 6.0 性能实测值。

## 固定工作负载

| 编号 | 工作负载 | 对照内容 |
|---|---|---|
| B01 | U1 单字段多条件、U2 父子组、U3 显式分组，轮换空值、1 个及 100 个 IN 参数 | 分别测首次解析、热缓存构建与参数绑定。4.4 用 autoClose 和 DaoLogicGroup 等价写法 |
| B02 | 128 个请求、8 个线程交替租户和别名，重复 100 轮 | L14 结果、错绑次数、吞吐、分配量。每次独立创建构建器 |
| B03 | A01 报表和 A03 分组分页 | 对比 4.4 whenExpr、6.0 whenExpr、结构化条件及 Lambda。固定排序，检查组数、返回值与 SQL 条数 |
| B04 | 关联分页，分别取 0、1、20、500、501 个不同根 ID，每个根有 4 个子行 | 不查总数时执行 1、2、2、2、3 条查询。请求总数增加 1 条，核对顺序、完整集合及无 N+1 |
| B05 | 单行 JSON 连续改 5 个路径，另做 W03 的 1001 条批量写入 | 单条 UPDATE 同列只赋值一次，分别记录预检查、DML、事务数和 JDBC 批次。不得把提交次数当作网络往返次数 |

B01 另测 [U1 多个名称或ID模糊匹配](../../../docs/simple-dao-6-guide.md#多个名称或id模糊匹配)。分别使用 String、Integer、Long 主键和 0、1、2 个关键词。两版使用相同的手写请求，4.x 通过 `@OR(autoClose = true)` 限定作用域。先核对非空关键词各产生两个 LIKE，只有数字主键需要 CAST，启用和租户条件保持在 OR 组外。用 `GuideBaselineTest#u01_nameOrId*` 核对结果后再测构建成本。

B03 大样本把订单表 9 行复制 10000 次，第 k 份的 id 加 9k，k 从 0 开始，其他字段保持不变。T1 共 80000 行，A 组命中 20000 行、总和 1400000，B 组命中 0 行，C 组命中 20000 行、非空金额 10000 个。相同索引、统计信息和数据库快照，固定阈值 100；先在小数据上确认零命中、NULL、边界和类型。

## 如何复测

1. 两个版本独立编译并运行，记录提交、操作系统、CPU、JDK、JVM 参数、堆和 GC、Hibernate、数据库及驱动版本、事务隔离、连接池、日志和缓存设置。确认加载的是对应版本的构件。关闭调试 SQL 日志，另用 StatementInspector 按次捕获 SQL。H2 和 PostgreSQL 分进程运行。
2. B01 冷启动用 10 个独立 JVM，计时从首次解析 DTO 开始，不含进程启动。热测试每个 JVM 预热 2000 次，测 5 轮，每轮 3000 次，消费语句与参数摘要。两版各 3 个 JVM，顺序 AB、BA、AB。分别记录单次分配字节、线程 CPU 时间、经过时间，不能据此推断接口延迟。
3. B02 使用固定线程池和起跑屏障，先预热 10 轮。B03～B05 每个场景先预热 10 次，正式测量 5 轮，每轮 30 次。每轮交换版本先后，隔离数据库写入，重置数据和清理会话不纳入计时。记录每次耗时、结果摘要、SQL 次数和错误。分别报告中位数和 p95，保留原始样本。测试夹具初始化、DDL 和清理不计入业务 SQL。
4. 记录跳过用例及原因。用 PostgreSQL 验收真实聚合与 JSON 类型，用现有 H2 套件验收集合分页。未测数据库标为未验证。4.4 下不存在的新语法使用等价输入，不把不同查询结果的耗时放在一起。

## 建议判定

- 结果、参数类型、租户隔离、事务回滚或返回行顺序错误，均应阻止该能力切换。未声明排序时比较多重集，不能忽略重复行。
- SQL 条数超过上述预算时先定位额外查询。相同配置下，若热构建 CPU 或分配量中位数、数据库 p95 比基线增加超过 10%，交换顺序再测一轮，仍超出则记录原因并评审。10% 是排查阈值，不是承诺的性能提升。
- 采集报告至少包含下表，分母为零时报告绝对差。禁止把规划目标、历史聊天中的数字或参考 SQL 结果当作候选实测值。

| 用例 / 指标 / 单位 | 基线提交与数值 | 候选提交与数值 | 差异 | 结果一致 | 原始样本位置 / 复测结论 |
|---|---|---|---|---|---|
| B01～B05 分项记录 | 待测 | 待测 | 待测 | 待验 | 待填 |

## 执行入口

以下是现有基线可运行的回归命令。6.0 专项对照和性能采集程序安排在实现前的测试准备阶段。不要直接在新分支切回旧版覆盖未提交改动。

```bash
mvn -pl simple-dao-core -am test -P '!01-跳过测试'
mvn -pl simple-dao-examples -am -Dtest=BatchCreateTest,CollectionFetchPaginationTest -Dsurefire.failIfNoSpecifiedTests=false test -P '!01-跳过测试'
mvn -pl simple-dao-examples -am -Dtest=DaoExamplesTest,DaoJsonExamplesTest,DaoQueryExamplesTest -Dsurefire.failIfNoSpecifiedTests=false test -P '!01-跳过测试'
mvn -pl simple-dao-code-gen -am -Dtest=DaoLogicGroupCodegenTest,GeneratedScopeJpaExecutionTest -Dsurefire.failIfNoSpecifiedTests=false test -P '!01-跳过测试'
```
