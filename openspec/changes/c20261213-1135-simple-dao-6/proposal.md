# Simple DAO 6.0.0 版本规划

## Why

4.4.0 已覆盖业务需要，但注解映射、条件计算、SQL 拼接、参数收集散落在多个构建器中。例如同一个聚合指标在 SELECT、HAVING、ORDER BY 中重复出现时，每处都得单独维护绑定顺序。6.0 以操作为单位统一这些规则，让新增能力只需实现一次。

## What Changes

- 保留 DTO 注解作为首选入口，每个操作独立持有目标字段、域、JSON 路径、启用条件和参数来源。Lambda 可补充或单独构建相同操作。
- 先打通一条可执行的统计查询，包含三层 AND / OR、指标级 CASE、分组计数和真实 JPA 执行。再逐步迁移普通查询、写入和生成器。
- 以 4.4.0 的 `14d143e5` 为对照，保留 `whenExpr`。新旧实现分别运行相同用例，按功能切换，避免在同一业务请求上执行两次写入。

## Capabilities

### New Capabilities

- `operation-model` 统一注解和编程式操作、绑定、约束与执行规则。
- `conditional-aggregation` 提供结构化条件聚合及与表达式入口一致的统计语义。

### Modified Capabilities

现有运行时与代码生成规范继续作为兼容性基线。本提案不删除 4.4 接口。

## Impact

涉及 annotations、core、JPA、starter、生成器和示例。保留 Hibernate 方言和现有依赖。当前仅规划，版本号、制品坐标、发布与旧接口移除均需另行决定。

阅读顺序为[架构设计与用例](design.md)、[操作规范](specs/operation-model/spec.md)、[条件聚合规范](specs/conditional-aggregation/spec.md)、[实施清单](tasks.md)。
