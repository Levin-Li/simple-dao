## ADDED Requirements
### Requirement: 保留组合搜索
生成器 SHALL 对具备独立名称和单一字符串或数值标识的命名实体生成 containsNameOrIdList，保留权限和外层过滤。
#### Scenario: 多关键字
- **WHEN** 输入多个名称或主键片段
- **THEN** 组内按或匹配，数值主键转换为字符串，外层条件仍生效
#### Scenario: 不支持组合查询
- **WHEN** 字段冲突或主键不合规
- **THEN** 不生成重复或错误字段
### Requirement: 值对象布尔字段生成稳定
生成器 SHALL 使同时具备 Boolean getX 和 boolean isX 的 Boolean 字段保持原始三态，结果不受 Java 属性描述器读取方法顺序影响。
#### Scenario: 两个读取方法
- **WHEN** 一个读取方法将 null 映射为 false，另一个返回原始值
- **THEN** Mapper 通过已有的原字段复制通道保留 null、false 和 true，连续生成结果一致
