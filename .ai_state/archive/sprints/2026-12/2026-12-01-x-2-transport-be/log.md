# Log — 2026-12-01-x-2-transport-be

- 2026-12-01 start: path=Refactor item=x-2-transport-be

## 2026-12-01 collect
- rebase+ff 合入 5 commit
- 偏离（主 agent 接受）：AC1 不用 forward-headers-strategy=framework（会用客户端可控的 XFF 最左项改写 remoteAddr 并剥离 XFF，致 IP 伪造绕过受信校验），改自写 TrustedForwardedProtoFilter 仅对受信代理采信 X-Forwarded-Proto，策略显式 none
- AC2 dev 覆盖未做（不改用户本地 dirty 的 application-dev.yml）：localhost 访问不受影响；局域网 http 访问需本地加 security.refresh-cookie-secure: false
- 部署需知：反代覆盖 X-Forwarded-Proto $scheme 与 X-Forwarded-For $proxy_add_x_forwarded_for；反代地址须在 security.trusted-proxies.cidrs（IPv6 回环需显式 ::1）
- 遗留：McpProperties Java 默认仍 http（yml 基线已 https）；Error 路径未在真实 Tomcat 验证；local 模式 E2E 会话仍在通用缓存（被驱逐仅触发重新握手）
- 2026-12-01 review 3f80053a: PASS (2 findings)
- 2026-12-01 shipped (evidence ee60d25c9593, review 3f80053a-1c7c-4611-ad75-818457cb2f54)
