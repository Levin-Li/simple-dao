## ADDED Requirements
### Requirement: 4.3.0 生成器完整性
生成器 SHALL 保留名称或 ID 组合查询、个人设置归属隔离和可空布尔值稳定复制，使用 Java 17 目标字节码。
#### Scenario: 使用方通过私服刷新插件
- **WHEN** 使用方解析发布的 4.3.0-SNAPSHOT 并进行全量检查
- **THEN** 公共实体、工作流和报表中心的默认输出与已提交源码在忽略生成时间后完全一致
