---
sprint: "2026-12-02-be-5-jdk25"
path: "Refactor"
created: "2026-12-02"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-5-jdk25"
base_commit: "85072fc"
review_ignore: []
---

# Design — JDK 25 写法 + 虚拟线程

## 背景
2026-12-01 扫描（代码已大体现代：switch 箭头 77、文本块 28、var 76、模式匹配 13、toList 15）。剩余：@Data 请求 DTO 23 个（可 record）；`Collectors.toList()` 4 处（RoleConvert:84、DeptConvert:80,94、UserConvert:150，确认是否之后被修改）；`java.util.Date` 在 TokenService（nimbus API 边界）与 ServerInfo；ThreadLocal 8 个（UserContext、DataPermissionContext、SystemDataScopeContext、LogAspect:60，其中 5 个 InheritableThreadLocal）；`catch (… ignored)` 可用 `_`；未开虚拟线程（tomcat.threads.max=200，AsyncConfig 平台线程池有界）。be-4 复审 P3：XssCleaner 残留未闭合开标签时应一律转义；SecurityRequestWrapper 类注释误称清洗 Header。

## 方案
- 请求 DTO 改 record：Jakarta Validation 注解在 record 组件上、Jackson 3 record 反序列化、调用方 getXxx() → xxx() 全量迁移；含 setter 修改（如 trim 规范化）的 DTO 用紧凑构造器实现，不能改 record 的（被框架要求可变）保留并说明。VO 含 @Sensitive 序列化的不改（风险大）。实体（MyBatis-Flex）不改。
- `Collectors.toList()` → `.toList()`（结果若被修改则保留可变列表并说明）。
- Date：TokenService 内部用 Instant 计算与比较，仅在 nimbus 边界 `Date.from(instant)`；ServerInfo 用 Instant + DateTimeFormatter。
- LogAspect 的 ThreadLocal 改为 @Around 局部变量（单方法内即可传递）；UserContext/DataScope 上下文保持 ThreadLocal（跨 filter/aspect 的 set/remove 生命周期，ScopedValue 改造量大，仅记录评估结论）。审查 InheritableThreadLocal 在虚拟线程与 @Async 线程池下的泄漏/串号风险：AsyncConfig 已关闭继承则说明；否则改为普通 ThreadLocal + 显式传递。
- 虚拟线程：`spring.threads.virtual.enabled: true`；审计等有界线程池保持（背压语义）；确认 Redisson/Hikari 在虚拟线程下无 synchronized pinning 热点（JDK 24+ 已解除 synchronized pinning）。
- `catch (X ignored)` → `catch (X _)`。
- be-4 P3：XssCleaner 若输出中仍有 `<` 后跟 `[A-Za-z/!?]`（即便无后续 `>`）则转义全部 `<`（显式 HTML 字段可安全拼接）；SecurityRequestWrapper 注释去掉 Header。
- 备选：UserContext 改 ScopedValue。否决：生命周期跨 Filter/Aspect/异步，改造面大，收益有限。

## 验收标准
- AC1: 请求 DTO 为 record（列出保留可变的例外及原因），校验与 JSON 绑定行为不变。验证: athena run --covers AC1 -- mvn -q -o -pl quantum-biz-system -am test -Dtest='*Request*Test,PageQueryValidationContractTest,VersionedSystemEditsTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: 无 Collectors.toList / java.util.Date（nimbus 边界除外）/ `ignored` 捕获变量（守卫测试）。验证: athena run --covers AC2,AC5 -- mvn -q -o -pl quantum-server -am test -Dtest='ModernJavaGuardTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC3: spring.threads.virtual.enabled=true；InheritableThreadLocal 风险处理有测试。验证: athena run --covers AC3 -- mvn -q -o test
- AC4: XssCleaner 残留开标签转义；注释修正。验证: athena run --covers AC4 -- mvn -q -o -pl quantum-common/quantum-common-security -am test -Dtest='Xss*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC5: LogAspect 无 ThreadLocal。验证: 同 AC2
- AC6: 运行时：真实 jar dev 启动 UP，日志中请求线程为虚拟线程（主 agent）。

## 允许写集
**/src/main/java/**、**/src/test/java/**、quantum-server/src/main/resources/application.yml

## 不做
ScopedValue 改造；结构化并发（预览特性）；依赖升级（be-9）。
