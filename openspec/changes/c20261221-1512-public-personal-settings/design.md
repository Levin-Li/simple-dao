## 设计
在 codeGenParams.publicPersonalEntities 中声明实体全名，要求 PersonalObject、MultiTenantPublicObject、OrganizedPublicObject，拒绝与 Shared 标记混用。生成请求仅允许选择 privateOwned，默认私有。可信入口提供当前租户、组织和用户及对应公开权限，禁止请求伪造。公有不携带拥有者，绝不通过对外请求指定其他人。列表复用生成的筛选、排序和分页；只有本人或可见范围内的空拥有者记录可返回。写操作另行校验原始归属。

## 实现与验证

PublicPersonalEntities 在生成前核对清单及拥有者列。create_evt.ftl 生成 privateOwned、bindOwnership 和创建前校验，service_impl.ftl 在事务内再次核对实际归属。simple_query_evt.ftl 在受信绑定后将个人条件改为本人或空拥有者，使用 CASE 表达式在分页前优先返回私有、组织、租户和平台项。未启用实体不生成这些分支。

生成器测试覆盖配置校验、模板选择及原有契约。消费项目 H2 实测生成的 create、query、分页、普通用户越权与仅本人查询。DAO 示例在 PostgreSQL 执行，方言限定的 testNativeSQL 另在 H2 MySQL 兼容模式执行。迁移需由消费项目负责，生成器不修改旧库。详见[公开、共享与私有设置指南](../../../simple-dao-code-gen/src/main/resources/公开共享与私有设置指南.md)。
