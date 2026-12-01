---
sprint: "2026-12-01-x-2-transport-be"
path: "Refactor"
created: "2026-12-01"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "x-2-transport-be"
base_commit: "175e572"
review_ignore: []
---

# Design — 传输层加固（后端）+ E2E 加固（x-1 review）

## 背景
扫描：HSTS 因 TLS 在反代终止、未配 forward-headers 而不下发；X-XSS-Protection 已废弃（SecurityConfig:189）；无 Referrer-Policy / Permissions-Policy；refresh cookie 基线 secure=false（application.yml:93）；MCP issuer 默认 http://（application.yml:71-72）。x-1 review 5 条 P3（见 roadmap AC5）。

## 方案
- `server.forward-headers-strategy: framework`（ForwardedHeaderFilter），配合已有 trusted-proxies；HSTS 由 Spring Security 在 isSecure 时下发（max-age 1 年、includeSubDomains）。
- 安全头：删 X-XSS-Protection；加 `Referrer-Policy: strict-origin-when-cross-origin`、`Permissions-Policy: camera=(), microphone=(), geolocation=()`；API 响应 CSP 维持。
- refresh cookie：`security.refresh-cookie-secure` 基线默认 true；dev profile 显式 false（本地 http 联调）。
- MCP issuer：默认值改 https；dev 覆盖为本地 http。
- E2E 加固：白名单匹配改用规范化路径（servletPath + pathInfo），原始 URI 含 `;`、编码分隔符、`//`、`..` 时直接 40010（不依赖防火墙配置）；链级回归测试覆盖 `GET /crypto/..;/system/user/list` 等；响应缓冲上限（配置项 security.crypto.max-response-bytes，默认 8MB），超限返回加密 500；local 缓存模式下 nonce 用独立 Caffeine（expireAfterWrite 120s，无容量上限之外的驱逐——用 maximumWeight 足够大或独立实例）；捕获 Throwable 中的 Error 并改写为加密 500 后重新抛出前写出；E2eResponseWrapper 覆盖 sendRedirect（加密包装 Location 到 Result 或 3xx 时带 X-E2E 且 body 加密）；E2eProperties 私钥字段 @ToString.Exclude。

## 验收标准
- AC1: 经反代头（X-Forwarded-Proto=https，来自受信代理）时响应含 HSTS；来自非受信地址的伪造头不生效。验证: athena run --covers AC1,AC3 -- mvn -q -o -pl quantum-common/quantum-common-security,quantum-server -am test -Dtest='TransportSecurityTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: refresh cookie 基线 Secure；dev 覆盖为非 secure。验证: athena run --covers AC2,AC4 -- mvn -q -o -pl quantum-server -am test -Dtest='ConfigBindingContractTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC3: 无 X-XSS-Protection，含 Referrer-Policy 与 Permissions-Policy。验证: 同 AC1
- AC4: MCP issuer 基线 https。验证: 同 AC2
- AC5: E2E 加固五项各有测试（非规范路径拒绝、缓冲上限、nonce 不被容量驱逐、Error/redirect 不泄明文、toString 不含私钥）。验证: athena run --covers AC5 -- mvn -q -o -pl quantum-common/quantum-common-security -am test -Dtest='E2e*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC6: 编译。验证: athena run --covers AC6 -- mvn -q -o -DskipTests compile

## 允许写集
quantum-common/quantum-common-security/**、quantum-common/quantum-common-cache/**、quantum-mcp/src/main/resources/**、quantum-server/src/main/resources/application.yml、quantum-server/src/main/resources/application-dev.yml（仅新增覆盖项，不改既有值）、quantum-server/src/test/**

## 不做
nginx/TLS 终止配置（仓库外）；前端 CSP（x-2-transport-fe）。
