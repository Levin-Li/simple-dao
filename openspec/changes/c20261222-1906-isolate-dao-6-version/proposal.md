## Why
6.0.0 从 14d143e5 分出后沿用了 4.3.0 的 revision。两个分支写入同一 Maven 快照路径，导致使用方意外加载不同生成模板和字节码。
## What Changes
6.0.0 分支使用 6.0.0-SNAPSHOT，同步模板和示例，加入版本一致性回归测试。
## Capabilities
### New Capabilities
- maven-version-isolation：分支间版本隔离。
## Impact
只影响本分支构件及其使用说明，不修改 4.3.0 或其使用方，不发布任何 6.0 构件。
