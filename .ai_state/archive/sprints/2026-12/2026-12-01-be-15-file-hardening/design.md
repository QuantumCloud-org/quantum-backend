---
sprint: "2026-12-01-be-15-file-hardening"
path: "Bugfix"
created: "2026-12-01"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-15-file-hardening"
base_commit: "e97cd01"
repro_test: ""
review_ignore: []
---

# Bugfix — 文件按 id 访问补数据范围 + instant 扩展名 + 判重限后端 + MCP 改密拦截 + 改密防爆破

## 当前行为
| # | 证据 | 现象 |
|---|---|---|
| B1 | SysFileServiceImpl selectById/downloadById/previewById/deleteByIds（:201 一带） | 按 id 取行不做数据范围判断；有权限码者知道 id 即可读/删范围外文件（IDOR，be-12 review） |
| B2 | SysFileServiceImpl:168、FileInstantRequest:14 | instant 用请求 originalName、副本 extension，不走扩展名白名单；可把 png 挂成 invoice.html |
| B3 | SysFileServiceImpl:139 sameContent | 只按 sha256+size，不限 storage_type/bucket；切换后端后复用旧后端 path，新行无法下载 |
| B4 | McpSecurityConfig 独立过滤链 | 未拦截 pwdResetRequired（be-13） |
| B5 | SysUserServiceImpl:279 changePassword | 旧密码错误不计入登录失败计数，可在通用限流内持续猜测 |

## 期望行为
- B1 按 id 的读/下载/预览/删除仅对当前数据范围内（dept_id/create_by，走 @DataScope + applyDataScope）的行生效；范围外与不存在同样返回 404 语义（不泄露存在性）；超管/ALL 不受影响。
- B2 originalName 扩展名（忽略大小写）必须等于副本 extension，且在上传白名单内；否则 400。
- B3 判重条件增加 storage_type = 当前后端，rustfs 另加 bucket。
- B4 MCP 链对 pwdResetRequired 用户同样返回 40301（或 MCP 协议对应错误），复用 be-13 的判定，不复制逻辑。
- B5 改密旧密码错误复用登录失败计数/锁定策略（同一计数源），锁定后改密与登录一致地拒绝。

## 不变行为
- 范围内文件的读/下载/预览/删除行为与响应不变；引用计数删除不变。
- 正常 instant 命中/回退语义不变。
- 已改密用户的 MCP 使用不受影响。

## 验收标准
- AC1: B1 范围外 id 读/下载/预览/删除均 404 语义，范围内正常。验证: athena run --covers AC1,AC2,AC3 -- mvn -q -o -pl quantum-biz-system -am test -Dtest='SysFileServiceImplTest,SysFileDedupeTest,SysFileScopeTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: B2 扩展名不符或不在白名单 → 400。验证: 同 AC1
- AC3: B3 判重 SQL 含 storage_type（rustfs 含 bucket）。验证: 同 AC1
- AC4: B4 MCP 链拦截。验证: athena run --covers AC4 -- mvn -q -o -pl quantum-common/quantum-common-security,quantum-mcp -am test -Dtest='PasswordChangeRequired*Test,Mcp*Security*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC5: B5 改密旧密码错误计入失败计数并在锁定后拒绝。验证: athena run --covers AC5 -- mvn -q -o -pl quantum-biz-system -am test -Dtest='ProfilePassword*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC6: 编译。验证: athena run --covers AC6 -- mvn -q -o -DskipTests compile
