## ADDED Requirements
### Requirement: 保留组合搜索
生成器 SHALL 对具备独立名称和单一字符串或数值标识的命名实体生成 containsNameOrIdList，保留权限和外层过滤。
#### Scenario: 多关键字
- **WHEN** 输入多个名称或主键片段
- **THEN** 组内按或匹配，数值主键转换为字符串，外层条件仍生效
#### Scenario: 不支持组合查询
- **WHEN** 字段冲突或主键不合规
- **THEN** 不生成重复或错误字段
