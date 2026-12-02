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
- 2026-12-02 resumed at impl (head 96aab716ae3886d0f67d4bcb8ab8d3dd169287a9)

## 2026-12-02 runtime-verify (AC5)
- 用户在浏览器（Edge）用 admin 完成强制改密：登录→跳 /change-password→改密成功（后端日志：PUT /system/user/profile/password 后强制下线 userId 1）→ 用新密码重新登录正常进入系统
- DB 只读核对：admin pwd_reset_required=0
- 过程中发现前端改密成功后被布局守卫拉回改密页（会话清理晚于导航）→ quantum-front d0f2e7b 修复（先清会话再导航，测试先红后绿）；Edge 原生 reveal 图标重复 → 6e1a406
- 2026-12-02 review c56c4a4c: PASS (1 findings)
- 2026-12-02 shipped (evidence fc732497bc5d, review c56c4a4c-22b8-4f7e-9962-c44442a363e7)
