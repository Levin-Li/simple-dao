# 条件聚合

## Purpose

让一个分组报表中的每个指标拥有独立的行判断条件，并以已有 4.4 表达式统计作为基准，保证结构化条件、动态参数和分页统计可验证。

## ADDED Requirements

### Requirement: 指标级 CASE
五种聚合 MUST 支持 when 和 whenExpr，且条件仅作用于当前聚合的操作数。

#### Scenario: 三层组合
- **WHEN** 同一组有未删除的 PAID 20、DONE 120、DONE 80 和已删除的 PAID 40，条件为未删除 AND (PAID OR (DONE AND 金额大于 100))
- **THEN** 普通计数为 4，条件计数为 2，条件总和为 140，平均为 70，最小为 20，最大为 120，结构化、表达式和编程式入口结果一致

#### Scenario: 反向嵌套与否定
- **WHEN** 使用 Or → And2 → Or3 表达 A OR (B AND NOT (C OR D))
- **THEN** 对四个布尔条件的 16 种组合逐一比较，均与原逻辑一致

#### Scenario: 全部未命中
- **WHEN** 一个非空组没有记录满足指标条件
- **THEN** 该组仍然存在，条件 SUM 和 COUNT 为 0，AVG、MIN、MAX 为 NULL，普通聚合不受影响

#### Scenario: 非空字段计数
- **WHEN** 两行均命中且其中一行的目标字段为 NULL
- **THEN** 行计数为 2，指定该字段的条件计数为 1

### Requirement: 条件声明校验
系统 MUST 在生成查询前校验结构，绑定时验证参数来源与目标类型。错误必须定位到声明类、字段和操作。

#### Scenario: 配置冲突
- **WHEN** 同时设置有效 when 和 whenExpr、存在多个根、显式空分组、重复别名或同一条件有多个参数来源
- **THEN** 拒绝执行并报告冲突，未配置条件的普通聚合照常工作

#### Scenario: 参数来源
- **WHEN** 外层指标字段为空，内层条件使用固定枚举值、布尔值或上下文阈值
- **THEN** 按内层目标类型绑定，缺少必需的引用时报错，禁止把条件静默移除

#### Scenario: 分页统计
- **WHEN** 同一指标用于 SELECT、HAVING、ORDER BY，且请求分页总数
- **THEN** 每个实际占位符都有匹配值，按 HAVING 后的分组数计数，列表与计数使用相同强制范围
