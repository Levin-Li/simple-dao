## Context
分叉点 14d143e5，d721634a 增加文档和示例，10edb76c 增加个人设置，均没有删除生成逻辑。6.0.0 未包含引入该逻辑的 ce29a035。
## Goals / Non-Goals
恢复原有组合条件，不更改版本或发布构件。
## Decisions
复用 4.3.0 的公开条件、主键类型判断与属性组并集。实际渲染和编译模板，在 H2 执行查询，覆盖字符串与数字主键及外层过滤。
## Risks / Trade-offs
排除字段重名、复合主键和冲突逻辑组，保留原 idList。
## Migration Plan
更新本机生成器后在使用方重新生成并严格核对。

## 验证结果
修复前移入回归用例后出现缺少 supportsNameOrIdSearch 的编译错误。修复后生成器测试 696 项通过，包括真实生成、编译、H2 查询、属性权限与个人设置。隔离 PostgreSQL 执行三组示例通过 115 项，方言限定的 DaoQueryExamplesTest.testNativeSQL 在隔离 MySQL 8.4 单独通过。MySQL 建库时 PostgreSQL 专用 jsonb 测试表不兼容，此次 MySQL 仅验证原生更新用例。
