# Repository Instructions

6.0.0 分支使用独立的 6.0.0-SNAPSHOT 坐标。见[需求](openspec/changes/c20261222-1906-isolate-dao-6-version/proposal.md)、[设计](openspec/changes/c20261222-1906-isolate-dao-6-version/design.md)、[验收](openspec/changes/c20261222-1906-isolate-dao-6-version/specs/maven-version-isolation/spec.md)、[任务](openspec/changes/c20261222-1906-isolate-dao-6-version/tasks.md)和[版本回归测试](simple-dao-code-gen/src/test/java/com/levin/commons/dao/codegen/MavenVersionIsolationTest.java)。

组合查询生成恢复：[需求](openspec/changes/c20261222-1759-restore-name-id/proposal.md)、[分支溯源和设计](openspec/changes/c20261222-1759-restore-name-id/design.md)、[验收](openspec/changes/c20261222-1759-restore-name-id/specs/name-id-search/spec.md)、[任务](openspec/changes/c20261222-1759-restore-name-id/tasks.md)。

生成器 Java 17 解析修复：[需求](openspec/changes/c20261210-2145-codegen-java17-parsing/proposal.md)、[验收规范](openspec/changes/c20261210-2145-codegen-java17-parsing/specs/codegen-java17/spec.md)、[任务](openspec/changes/c20261210-2145-codegen-java17-parsing/tasks.md)。

生成服务查询参数注释：[需求](openspec/changes/c20261119-2039-select-query-extra-conditions/proposal.md)、[验收规范](openspec/changes/c20261119-2039-select-query-extra-conditions/specs/select-query-extra-conditions/spec.md)、[任务](openspec/changes/c20261119-2039-select-query-extra-conditions/tasks.md)、[实现与验证](openspec/changes/c20261119-2039-select-query-extra-conditions/implementation.md)。

This repository is a public Simple DAO component. Follow the project development rules in `docs/project-development-rules.md`.

4.3.0 实体 Mapper 值对象复制规范：[设计](openspec/changes/c20261010-2100-deep-copy-entity-mappers/design.md)、[验收规范](openspec/changes/c20261010-2100-deep-copy-entity-mappers/specs/simple-dao-codegen/spec.md)、[任务](openspec/changes/c20261010-2100-deep-copy-entity-mappers/tasks.md)。

## 项目边界

- 当前工作区之外的任何文件、相邻仓库、独立前端仓库、依赖源码目录和本机其它项目默认均不属于本项目。
- 发现需求实际归属外部项目时，必须先明确告知用户该项目归属和当前工作区不包含对应实现；仅可进行只读定位，不得修改、生成、格式化、构建可能写入文件的命令或执行 Git 操作。
- 只有用户明确指定外部项目为本次目标，或明确授权跨项目修改后，才可以在该项目中写入。用户对功能归属的说明本身不构成跨项目修改授权。
- 即使外部项目代码已经被修改，也必须先向用户说明实际改动范围；除非用户明确要求，不得自行继续扩展、提交、发布或撤销外部项目改动。

## Required Verification

- Treat example tests as compatibility tests, not as optional demos.
- After every code change, run the core tests relevant to the touched module.
- After every code change that can affect DAO behavior, annotation parsing, query/update generation, JSON support, JPA behavior, examples, or public APIs, also run:

```bash
mvn -pl simple-dao-examples -am -Dtest=DaoExamplesTest,DaoJsonExamplesTest,DaoQueryExamplesTest -Dsurefire.failIfNoSpecifiedTests=false test -P '!01-跳过测试'
```

- `DaoExamplesTest`、`DaoJsonExamplesTest` 和 `DaoQueryExamplesTest` 共同构成关键端到端使用测试 for this project. Do not claim a code change is fully verified unless this test has been run successfully, or clearly report why it could not run.
- Documentation-only changes do not require `DaoExamplesTest`, but if code changes are already present in the same work session, run it before completion.

## Git 提交说明

- 本仓库的 git 提交说明默认必须使用中文，包括提交标题、正文说明，以及有实际内容的 git trailers。
- 继续遵守现有结构化提交协议，但除非用户明确要求其它语言，否则协议中的内容也要翻译成中文。

## 发布规则

- 每次发布必须先执行 `clean`，不允许单独执行 `deploy`。

- 用户要求发布版本时，默认只对被修改的模块执行 Maven `clean deploy`（使用 `-pl`，不默认使用 `-am`）。
- 若改动模块发布失败，再执行全项目 `clean deploy`。发布时不得跳过测试。
- 详细步骤见 `docs/release-workflow.md`。
- 不要自动修改版本号、POM、Git 标签或其他任何文件；版本管理由用户显式决定。

属性权限生成传递：[设计](openspec/changes/c20261017-1940-rbac-data-attr-group-codegen/design.md)、[任务](openspec/changes/c20261017-1940-rbac-data-attr-group-codegen/tasks.md)、[实现](openspec/changes/c20261017-1940-rbac-data-attr-group-codegen/implementation.md)。

包内使用说明：[RBAC 数据属性分组生成指南](simple-dao-code-gen/src/main/resources/RBAC数据属性分组生成指南.md)。

强制条件扩展：[设计](openspec/changes/c20261018-1227-mandatory-enum-scope/design.md)、[任务](openspec/changes/c20261018-1227-mandatory-enum-scope/tasks.md)。
强制条件扩展实现：[模块落点与验证](openspec/changes/c20261018-1227-mandatory-enum-scope/implementation.md)。

受信字典标量与 JSON 字符串列表强制范围：[需求](openspec/changes/c20261101-1354-mandatory-dictionary-scope/proposal.md)、[设计](openspec/changes/c20261101-1354-mandatory-dictionary-scope/design.md)、[验收规范](openspec/changes/c20261101-1354-mandatory-dictionary-scope/specs/mandatory-dictionary-scope/spec.md)、[任务](openspec/changes/c20261101-1354-mandatory-dictionary-scope/tasks.md)、[实现与验证](openspec/changes/c20261101-1354-mandatory-dictionary-scope/implementation.md)、[使用说明](manual.md#受信的枚举记录范围mandatorycondition)。

严格表达式作用域：[使用指南](docs/严格表达式求值作用域.md)。

限定内部类型导入修复：[需求](openspec/changes/c20261117-0100-qualified-type-imports/proposal.md)、[规范](openspec/changes/c20261117-0100-qualified-type-imports/specs/codegen-imports/spec.md)、[任务](openspec/changes/c20261117-0100-qualified-type-imports/tasks.md)。

属性分组常量引用：[需求](openspec/changes/c20261117-0200-rbac-group-constant-reference/proposal.md)、[验收规范](openspec/changes/c20261117-0200-rbac-group-constant-reference/specs/codegen/spec.md)、[任务](openspec/changes/c20261117-0200-rbac-group-constant-reference/tasks.md)。

关联列字段常量：[模板规范](simple-dao-code-gen/src/main/resources/simple.dao/codegen/template/entity/实体类开发规范.md)、[验收规范](openspec/changes/c20261117-1333-join-column-field-constant-guidance/specs/simple-dao-codegen/spec.md)、[任务](openspec/changes/c20261117-1333-join-column-field-constant-guidance/tasks.md)。

[公开、共享与私有设置指南](simple-dao-code-gen/src/main/resources/公开共享与私有设置指南.md)，见[设计](openspec/changes/c20261221-1512-public-personal-settings/design.md)、[验收](openspec/changes/c20261221-1512-public-personal-settings/specs/public-personal-settings/spec.md)及[任务](openspec/changes/c20261221-1512-public-personal-settings/tasks.md)。
