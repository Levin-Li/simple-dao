## ADDED Requirements
### Requirement: Maven 分支版本隔离
6.0.0 源码分支 SHALL 使用 6.0.0-SNAPSHOT 作为父工程、DAO 子模块和生成器的版本。
#### Scenario: 从根构建
- **WHEN** 构建 6.0.0 分支
- **THEN** 各 DAO 构件和内部依赖均解析至 6.0.0-SNAPSHOT，不写入 4.3.0-SNAPSHOT 的安装目录
#### Scenario: 模板或文档漂移
- **WHEN** 根 POM、生成模板或本分支接入示例重新使用旧快照坐标
- **THEN** 回归检查失败并定位不一致处
