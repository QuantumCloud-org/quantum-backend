# Log — 2026-12-01-be-13-password-policy

- 2026-12-01 start: path=Feature item=be-13-password-policy

## 2026-12-01 collect
- rebase+ff 合入 3 commit
- 契约（fe-10 用）：PASSWORD_CHANGE_REQUIRED code 40301 / HTTP 403；白名单 PUT /system/user/profile/password、POST /auth/logout、GET /auth/info、POST /auth/refresh、GET /auth/captcha；改密 body {oldPassword,newPassword}，成功后该用户全部会话失效（含当前与 MCP）需重新登录；错误 400（旧密码错/新旧相同/长度 8-20/72 字节上限），409 版本冲突；登录响应与 /auth/info 含 pwdResetRequired
- 主 agent 裁定：全部会话失效（比 design 更严，撤销 MCP 授权）接受；MCP 链拦截转 be-15 AC4
- 密码强度实为 @Size(8,20)，抽 PasswordConstraints 单点
- AC5 待用户导入新 init.sql
- 2026-12-01 review 37b0775a: PASS (2 findings)
- 2026-12-01 paused at impl (head e97cd01314955d9bd814041cd0b7785d94a7bbf2): resume when 用户导入新 init.sql 且 fe-10 改密页可用后做 AC5 运行时验证
