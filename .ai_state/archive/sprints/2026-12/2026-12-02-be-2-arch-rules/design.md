---
sprint: "2026-12-02-be-2-arch-rules"
path: "Refactor"
created: "2026-12-02"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-2-arch-rules"
base_commit: "718ff06"
review_ignore: []
---

# Design — 模块依赖图与 pom 卫生（D26：不引入 ArchUnit）

## 背景
扫描 A1–A4、P3、P4 与 2026-12-02 `mvn dependency:analyze`：biz 用 com.alpha.cache 却未声明 quantum-common-cache（靠 security 传递）；quantum-common-cache 声明 quantum-common-framework 却未使用；quantum-common-cache 声明 netty-buffer 未用；logging 模块含 OpenApiConfig/ApiGroupConfig/ApiDocProperties 与 springdoc（API 文档不属于日志）；根 pom build 对所有模块继承 native-maven-plugin；根 pom 同时设 java.version 与 maven.compiler.source/target（重复）；SysRoleController 曾直接注入 SysDeptMapper（核实是否仍存在）。analyze 对 Spring Boot starter 的「Unused declared」与其传递 jar 的「Used undeclared」属 starter 模式噪声，不逐条追平。

## 方案
- 显式声明：biz-system 声明 quantum-common-cache；各模块直接 import 的 com.alpha.* 兄弟模块必须显式声明（守卫测试：扫描各模块源码 import 的 com.alpha.<module> 包 ↔ pom 依赖）。
- 删除未用：quantum-common-cache 去掉 quantum-common-framework 与 netty-buffer（确认 Redisson 运行时自带）。
- API 文档配置迁到 quantum-server（或 framework，取依赖方向正确且改动最小者），logging 去掉 springdoc 依赖。
- native-maven-plugin 移到 quantum-server 的 build（或 native profile）。
- 删 maven.compiler.source/target，保留 java.version（Boot parent 由其推导 release）。
- Controller 不注入 Mapper：守卫测试扫描 *Controller.java 无 *Mapper 依赖（替代 ArchUnit 的轻量源码扫描），若仍有违例则移到 Service。
- 备选：引入 maven-enforcer + dependency:analyze failOnWarning。否决：starter 噪声导致误报，维护成本高。

## 验收标准
- AC1: 模块间依赖声明与源码 import 一致；cache 不再依赖 framework。验证: athena run --covers AC1,AC4 -- mvn -q -o -pl quantum-server -am test -Dtest='ModuleDependencyContractTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: logging 不含 OpenAPI 配置与 springdoc；swagger 在 dev 仍可用（配置类仍被扫描）。验证: athena run --covers AC2 -- mvn -q -o -pl quantum-server -am test -Dtest='ConfigBindingContractTest,ResultContractTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC3: native-maven-plugin 仅 server；根 pom 无重复编译属性；`mvn -q -o -DskipTests package` 成功。验证: athena run --covers AC3 -- mvn -q -o -DskipTests package
- AC4: 无 Controller 注入 Mapper。验证: 同 AC1
- AC5: 运行时：真实 jar 以 dev 启动 UP（主 agent）。

## 允许写集
pom.xml、**/pom.xml、quantum-common/quantum-common-logging/**、quantum-server/**、quantum-common/quantum-common-framework/**（如迁移 OpenAPI 配置）、quantum-biz-system/src/main/java/**/controller/**、quantum-biz-system/src/main/java/**/service/**

## 不做
LoginUser 与 spring-security-core 解耦（A3，跨模块面大）；操作日志归属重构（A5）。
