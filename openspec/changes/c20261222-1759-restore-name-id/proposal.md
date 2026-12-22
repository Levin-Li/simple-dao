## Why
4.3.0 的 ce29a035 增加组合搜索，6.0.0 从其父提交分叉，缺少生成支持。两个分支使用同名快照，导致部分查询参数在重新生成时消失。
## What Changes
移植组合搜索模型、模板及可执行测试。保留个人设置隔离。
## Capabilities
### New Capabilities
- name-id-search：名称和 ID 多值匹配。
## Impact
仅影响满足命名、标识和字段约束的查询请求对象。
