## Why
需要在有租户、组织和个人归属的模型中保留私有数据，并允许按当前层级公开。公开以对应归属 ID 为空表示，不能放宽其他个人实体的范围。
## What Changes
生成器按实体全名显式启用私有或公有创建及列表过滤，提供使用和升级说明。
## Capabilities
### New Capabilities
- public-personal-settings
## Impact
只影响显式选择的模型。业务授权和可信身份仍由调用方提供。
