---
sprint: "2026-12-01-be-3-dedupe"
path: "Refactor"
created: "2026-12-01"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-3-dedupe"
base_commit: "5f41bbb"
review_ignore: []
---

# Design — 单一 Result / 配置收敛 / Redis key 注册表 / 超管判断单点 / 字符串工具统一

## 背景
扫描 D1–D5：ResponseAdvice 自动包装与显式 Result 并存（74 接口中 71 已显式 Result，仅 3 个 void）；captcha 用 5 个 @Value 而 SecurityProperties 已绑 security 前缀；MybatisFlexConfig/AuditManagerMessage @Value、StartupDependencyVerifier Environment.getProperty；缓存 key 前缀散落 5+ 处（CacheKeyConstant、CacheConstants、CommonConstants:86-96、RateLimitFilter:34、RepeatSubmitFilter:41、OAuthTokenService:26-30、TokenService:42-48、LoginFailureLimiter）且 `cache:sys:dict::` 双冒号；SysDictTypeServiceImpl:151 私有 isAdmin 重写 UserContext.isAdmin，SysMenuServiceImpl:94 全限定名调用；字符串工具三套（hutool StrUtil、Spring StringUtils、未声明的 commons-lang3）。

## 方案
- D5：删 ResponseAdvice 与 @NoResultWrap；3 个 void 接口改显式 `Result<Void>`；swagger/actuator/error 本就不包装，行为不变。
- 配置：captcha 并入 SecurityProperties.Captcha；mybatis-flex 相关 @Value 收为一个 @ConfigurationProperties；StartupDependencyVerifier 改读已绑定的 Properties。
- 缓存 key：`quantum-common-cache` 的 CacheKeyConstant 为唯一注册表，统一 `quantum:{模块}:{实体}[:{id}]`；Spring Cache 前缀修正去双冒号；各 filter/service 改引用常量；加前缀唯一性测试。key 变化只影响运行期缓存（重启即重建，无持久数据）。
- 超管判断：只留 UserContext.isAdmin / LoginUser，删除重写。
- 字符串：业务代码统一 JDK `String.isBlank`/Spring `StringUtils.hasText`；移除 commons-lang3 使用（hutool 整体替换在 be-4）。
- 备选：保留 ResponseAdvice 删显式 Result。否决：71/74 已显式，删少的一方改动最小且类型可见。

## 验收标准
- AC1: 无 ResponseAdvice / NoResultWrap；所有 @*Mapping 返回 Result 或 ResponseEntity/void-流式（下载）。验证: athena run --covers AC1 -- mvn -q -o -pl quantum-server -am test -Dtest='ResultContractTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: captcha/mybatis-flex 配置经 Properties 读取，代码中无 `@Value("${security.` / `@Value("${mybatis-flex.`。验证: athena run --covers AC2,AC3,AC4 -- mvn -q -o -pl quantum-server -am test -Dtest='ConfigBindingContractTest,CacheKeyRegistryTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC3: 缓存 key 前缀全部来自 CacheKeyConstant，前缀唯一，无双冒号。验证: 同 AC2
- AC4: 无私有 isAdmin 重写与 commons-lang3 引用。验证: 同 AC2
- AC5: 编译。验证: athena run --covers AC5 -- mvn -q -o -DskipTests compile

## 允许写集
quantum-common/**、quantum-biz-system/**、quantum-mcp/**、quantum-server/src/test/**

## 不做
hutool 替换（be-4）；JDK 写法（be-5）。
