---
sprint: "2026-12-02-be-4-hutool"
path: "Refactor"
created: "2026-12-02"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-4-hutool"
base_commit: "08f5904"
review_ignore: []
---

# Design — 去 hutool-all：通用工具回归 JDK/Spring，专用能力用 hutool 单模块，XSS 线性清洗 + 全局默认关闭（D29）

## 背景
2026-12-02 盘点 main 代码 hutool import：StrUtil 19、IdUtil 5、CollUtil 5、FileUtil 3、UserAgent/UserAgentUtil 4、HtmlUtil 1（XssCleaner）、DigestUtil 1、NumberUtil 1、DesensitizedUtil 1、IoUtil 1、DateUtil 1、ListUtil 1、BeanUtil/CopyOptions 2、Captcha 3。全仓依赖 hutool-all 整包（扫描 P1）。

## 方案
- 回归 JDK / Spring（行为等价，逐处核对 null 语义）：StrUtil → `String#isBlank`/`strip` + Spring `StringUtils.hasText`；CollUtil/ListUtil → `Collection#isEmpty` 判空辅助（null 安全处显式写）/`List.of`；IdUtil.fastSimpleUUID → `UUID.randomUUID().toString().replace("-", "")`；DigestUtil → `MessageDigest` + `HexFormat`；FileUtil/IoUtil → `java.nio.file.Files` / `InputStream#transferTo`；NumberUtil → `BigDecimal`；DateUtil → `java.time`；BeanUtil/CopyOptions → 显式字段拷贝或 Spring `BeanUtils.copyProperties`（核对忽略 null 语义）。
- 保留 hutool 单模块（无等价轻量实现）：验证码 → `hutool-captcha`；UserAgent 解析 → `hutool-http`（或评估更小替代，结论写 log）；脱敏 DesensitizedUtil → `hutool-core`（若仅此一处则自实现手机号/邮箱/身份证脱敏三法，去掉 hutool-core）。
- XSS（2026-12-02 两轮 review 后修订）：XssCleaner 为线性正则清洗（possessive，最多 3 轮），去 script/style 块、完整注释、完整标签；最终单次扫描若仍有标签起始 `<[A-Za-z/!?]` 位于最后一个 `>` 之前则转义全部 `<`；不闭合的 `<` 原样保留；不依赖 jsoup。契约：线性时间、输出不含可执行标签、普通比较文本无损（已知损失：`a<b && c>d` 类形如完整标签的文本）。
- 根 pom：删除 hutool-all 版本管理，改为所需单模块（同一 hutool.version）；不引入 jsoup。
- D29：全局入参 XSS 剥离默认关闭（security.xss-enabled=false），SecurityProperties 为唯一开关；XssCleaner 为显式工具。
- 守卫：源码无 `cn.hutool.core.util.StrUtil` 等已替换类引用；无 hutool-all 依赖（ModuleDependencyContractTest 或新守卫）。
- 备选：整体保留 hutool-all。否决：为少量简单方法引入大包，依赖面与 CVE 面大（扫描 P1）。

## 验收标准
- AC1: 无 hutool-all；仅剩 design 列出的单模块。验证: athena run --covers AC1 -- mvn -q -o -pl quantum-server -am test -Dtest='ModuleDependencyContractTest,HutoolUsageGuardTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: 替换处行为等价（null/空白/大小写语义），既有测试全绿。验证: athena run --covers AC2 -- mvn -q -o test
- AC3: XssCleaner 线性、输出无可执行标签（含属性内 `<` 隐藏标签、拆分重组、未闭合块）、普通比较文本无损；2MB 对抗输入有限时。验证: athena run --covers AC3 -- mvn -q -o -pl quantum-common/quantum-common-security -am test -Dtest='Xss*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC4: 验证码、UA 解析、脱敏功能不变（测试）。验证: athena run --covers AC4 -- mvn -q -o -pl quantum-biz-system,quantum-common/quantum-common-framework -am test -Dtest='Captcha*Test,UserAgent*Test,Sensitive*Test,Desensitiz*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC5: 编译与运行时启动 UP（主 agent）。验证: athena run --covers AC5 -- mvn -q -o -DskipTests package

## 允许写集
**/src/main/java/**、**/src/test/java/**、**/pom.xml

## 不做
JDK 25 写法（be-5）；依赖升级（be-9）。
