---
sprint: "2026-12-01-be-13-password-policy"
path: "Feature"
created: "2026-12-01"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-13-password-policy"
base_commit: "fe44c56"
review_ignore: []
status: "paused"
resume_when: "用户导入新 init.sql 且 fe-10 改密页可用后做 AC5 运行时验证"
paused_stage: "impl"
---

# Design — 首次登录强制改密 + 自助改密 + 种子 admin 哈希修正（D19）

## 背景
D19。现状无自助改密接口、无强制改密；前端改密入口已收起等后端契约。运行时发现：init.sql 种子 admin 密码哈希缺 `{bcrypt}` 前缀，而 SecurityConfig 使用 DelegatingPasswordEncoder("bcrypt") 且无无前缀兜底 → 种子账号无法登录。

## 方案
- schema：sys_user 加 `pwd_reset_required int2 NOT NULL DEFAULT 0`。
- 置位：管理员新建用户、管理员重置密码、导入用户 → 1；种子 admin → 1。
- 种子 admin 密码：改为主 agent 提供的 `{bcrypt}` 前缀哈希（用户指定的初始密码，明文不入库不入文档）。
- 拦截：LoginUser 携带 pwdResetRequired；为 1 时除白名单（改密、登出、GET /auth/info、refresh、captcha）外返回专用业务码 PASSWORD_CHANGE_REQUIRED（HTTP 403）；放在 Spring Security 过滤链（TokenAuthenticationFilter 之后），不在业务层散落。
- 改密：`PUT /system/user/profile/password` {oldPassword,newPassword}：校验旧密码、新旧不同、强度（与现有密码 @Pattern 抽常量单点）；成功清标记、失效该用户其他会话（复用现有机制）。
- 登录响应与 GET /auth/info 增加 `pwdResetRequired`。
- 备选：各 Controller 判断。否决：散落易漏。

## 验收标准
- AC1: 新建/重置/导入后标记为 1；种子 admin 为 1 且哈希带 {bcrypt} 前缀。验证: athena run --covers AC1 -- mvn -q -o -pl quantum-biz-system,quantum-server -am test -Dtest='SysUserServiceImpl*Test,InitSqlContractTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: 标记为 1 时非白名单接口返回专用码，白名单可用。验证: athena run --covers AC2 -- mvn -q -o -pl quantum-common/quantum-common-security,quantum-biz-system -am test -Dtest='PasswordChangeRequired*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC3: 改密校验旧密码/强度/新旧不同，成功清标记并失效其他会话。验证: athena run --covers AC3 -- mvn -q -o -pl quantum-biz-system -am test -Dtest='ProfilePassword*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC4: 编译。验证: athena run --covers AC4 -- mvn -q -o -DskipTests compile
- AC5: 运行时：用户导入新 init.sql 后 admin 首次登录被要求改密，改密后正常访问。

## 允许写集
quantum-biz-system/**、quantum-common/quantum-common-security/**、quantum-common/quantum-common-framework/**、deploy/init.sql、quantum-server/src/test/**

## 不做
前端改密页（fe-10）；密码过期策略。
