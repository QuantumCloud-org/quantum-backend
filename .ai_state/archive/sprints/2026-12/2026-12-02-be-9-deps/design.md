---
sprint: "2026-12-02-be-9-deps"
path: "Refactor"
created: "2026-12-02"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-9-deps"
base_commit: "2baa73d"
review_ignore: []
---

# Design — Spring Boot 4.2.0 + 依赖补丁 + 版本覆盖核对

## 背景
`versions:display-*`（2026-12-02）：spring-boot-starter-parent 4.1.2→4.2.0（D11 已批准）、nimbus-jose-jwt 10.10→10.11、postgresql 42.7.14→42.7.15、s3 2.59.3→2.59.15、springdoc 3.2.0→3.2.1。根 pom 显式覆盖了 Boot 管理的版本：tomcat.version 11.0.29、netty.version 4.2.21.Final、jackson-bom.version 3.3.0、jackson-2-bom.version 2.23.0、hikaricp.version 7.1.0 等；升 Boot 后若覆盖值低于 4.2.0 BOM，则是降级。be-5 复审 P3：RequestConcurrencyProperties 缺 @Min(1)，中断路径无测试。

## 方案
- 升 parent 到 4.2.0；升上述补丁版本。
- 逐个核对显式版本覆盖：读取 4.2.0 的 spring-boot-dependencies 管理版本（`mvn help:effective-pom` 或 BOM pom），覆盖值 ≤ BOM 的删除覆盖（回归 Boot 管理，单一来源）；高于 BOM 的保留（修 CVE，或避免随 Boot 升级降级），逐项注释原因与删除条件。（主 agent 2026-12-02 修订：原「仅 CVE 才留」会把 Jackson 3.3.0→3.1.8、Netty 4.2.21→4.2.20 降级，与升级目标相反。）
- 读 Spring Boot 4.2 release notes 的 breaking changes / deprecations，排查本仓用到的配置键与 API（属性重命名、自动配置变化、虚拟线程、Jackson、Security、Actuator）。
- be-5 P3：RequestConcurrencyProperties 加 @Validated @Min(1)（max）与超时正值约束；补中断路径测试（恢复中断标志、返回 503、不泄漏许可）。
- 备选：等 4.2.x 补丁版。否决：D11 已批准 4.2.0，本仓为脚手架无线上风险。

## 验收标准
- AC1: parent=4.2.0；versions:display-property-updates / parent-updates 无落后项（报告列出例外）。验证: athena run --covers AC1 -- mvn -q -o -DskipTests package
- AC2: 全量测试通过。验证: athena run --covers AC2 -- mvn -q -o test
- AC3: 版本覆盖清单逐项结论（删/留及原因）写入报告；根 pom 无低于 BOM 的覆盖。验证: 同 AC2（ConfigBinding/Module 守卫）+ 报告
- AC4: RequestConcurrencyProperties 约束与中断测试。验证: athena run --covers AC4 -- mvn -q -o -pl quantum-common/quantum-common-framework -am test -Dtest='RequestConcurrency*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC5: 运行时：真实 jar dev 启动 UP、Swagger 200、验证码与登录握手可用（主 agent）。

## 允许写集
pom.xml、**/pom.xml、quantum-common/quantum-common-framework/**、必要的源码适配（列在报告）

## 不做
JDK 26；跨主版本的第三方库升级（redisson/mybatis-flex 主版本）。
