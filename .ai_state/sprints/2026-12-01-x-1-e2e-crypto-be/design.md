---
sprint: "2026-12-01-x-1-e2e-crypto-be"
path: "System"
created: "2026-12-01"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "x-1-e2e-crypto-be"
base_commit: "02ccb6f"
review_ignore: []
status: "paused"
resume_when: "前端 x-1 合入后浏览器联调 AC7"
paused_stage: "impl"
---

# Design — 应用层端到端加密（后端网关 = Spring Security 过滤链）协议 v1

## 背景
需求「E2E 加密方案（X-1）」与 D21（默认开启，含 dev）。后端无独立网关，入口为 Security 过滤链（TokenAuthenticationFilter → PasswordChangeRequiredFilter → RateLimitFilter → RequestWrapperFilter → RepeatSubmitFilter；MCP 为独立链）。本刀定义线协议（前端 x-1-e2e-crypto-fe 按此实现）并实现后端。

## 线协议 v1（权威契约）
1. 服务端签名密钥：长期 ECDSA P-256。私钥来自 `security.crypto.signing-private-key`（PKCS#8 base64，环境变量 SECURITY_CRYPTO_SIGNING_PRIVATE_KEY 注入，**不入仓库**）。prod profile 在 enabled 且未配置时启动失败；非 prod 未配置时启动生成临时密钥并 WARN，且提供 `GET /crypto/server-key` 返回 SPKI 公钥（仅非 prod，供 dev 前端首次信任）。prod 前端在构建期固定公钥（pin）。
2. 握手：`POST /crypto/handshake`（匿名、白名单、按 IP 限流）请求 `{v:1, clientPub}`（clientPub=未压缩 P-256 公钥 65 字节 base64）。服务端生成临时 ECDH 密钥对，ECDH → shared；salt=32 随机字节；`key = HKDF-SHA256(shared, salt, info="quantum-e2e-v1", 32)`；`kid` = 16 随机字节 base64url。响应 `{v:1, kid, serverPub, salt, expiresIn, sig}`，`sig` = ECDSA-SHA256(签名私钥, `"quantum-e2e-v1|" + clientPub + "|" + serverPub + "|" + salt + "|" + kid`)，DER 转 P1363（r||s 64 字节）base64，便于 WebCrypto 校验。密钥存 Redis `quantum:crypto:session:{kid}` → {key, deviceId}，TTL 30 分钟滑动；绑定请求头 X-Device-Id，后续请求设备不符即拒。
3. 请求（非白名单全部方法）：头 `X-E2E-Kid`、`X-E2E-Ts`（毫秒）、`X-E2E-Nonce`（16 字节 base64）、`X-E2E-Iv`（12 字节 base64）。AAD = `METHOD + "\n" + pathWithQuery + "\n" + ts + "\n" + nonce + "\n" + kid`（pathWithQuery 为去掉 context-path 后的原始 URI + `?` + 原始 query，无 query 不带 `?`）。有 body：body 为 `{"ct": base64(AES-256-GCM(key, iv, plaintext, AAD))}`，Content-Type application/json，解密后明文须为 JSON。无 body：头 `X-E2E-Ct` = base64(GCM(空明文))，用于认证 method/path/query。
4. 防重放：|now−ts| ≤ 60s；nonce 以 `quantum:crypto:nonce:{kid}:{nonce}` setIfAbsent，TTL 120s，重复即拒。
5. 响应：对已加密请求的所有响应（含过滤器与异常处理写出的错误，如 401/403/429/500）统一加密：body `{"v":1,"iv":…,"ct":…}`，AAD = `"resp\n" + nonce`，响应头 `X-E2E: 1`。流式下载/导出属白名单不加密。
6. 加密层错误（明文 JSON，不加密，HTTP 400）：`40010 E2E_INVALID`（格式/解密/AAD/设备不符/时间窗）、`40011 E2E_KEY_EXPIRED`（kid 不存在或过期 → 前端重新握手后重试一次）、`40012 E2E_REQUIRED`（开启时收到未加密的非白名单请求）、`40013 E2E_REPLAY`。
7. 白名单（不加密不校验）：/crypto/**、文件 upload / upload/batch / download/** / preview/**、/system/file/check 与 /system/file/instant 之外的二进制路径、/system/user/import、/system/user/export、/mcp/**、/oauth/**、/.well-known/**、/actuator/**、swagger（/swagger-ui/**、/v3/api-docs/**、/doc.html）、/error、/auth/captcha（图片）。**/auth/login、/auth/refresh 不在白名单（需先握手）**。
8. 开关：`security.crypto.enabled` 默认 true（D21）；false 时不校验、不加密、/crypto/handshake 仍可用。

## 方案（实现）
- `quantum-common-security` 新增 `crypto` 包：`E2eCryptoService`（握手、HKDF、AES-GCM、签名，均 JDK 标准 API：KeyPairGenerator EC secp256r1、KeyAgreement ECDH、Mac HmacSHA256 实现 HKDF、Cipher AES/GCM/NoPadding、Signature SHA256withECDSA；无新第三方依赖）、`E2eCryptoFilter`（OncePerRequestFilter，置于 Security 链最前、CORS 之后，使其后所有写出均可被响应包装加密）、请求/响应包装器、`E2eProperties`、`CryptoController`（handshake、server-key）。
- CORS：放行请求头 X-E2E-*；暴露响应头 X-E2E。
- RequestWrapperFilter 的 2MB 明文上限不变；E2eCryptoFilter 对密文体限 3MB。
- 日志/LogAspect/校验/防重复提交拿到的都是明文（解密在其前）。
- 备选：在 ResponseBodyAdvice + RequestBodyAdvice 实现。否决：覆盖不到过滤器与异常处理写出的响应。

## 验收标准
- AC1: 握手往返：客户端用 JDK 模拟 ECDH/HKDF 得到相同 key；签名可被公钥验证（P1363 格式）。验证: athena run --covers AC1,AC2,AC3,AC4,AC5 -- mvn -q -o -pl quantum-common/quantum-common-security -am test -Dtest='E2e*Test' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: 加密请求解密后下游拿到明文；篡改 ct / AAD（改 path、query、method）/ 设备不符 → 40010。验证: 同 AC1
- AC3: 重放（同 nonce）→ 40013；ts 超窗 → 40010；kid 过期 → 40011；未加密非白名单 → 40012。验证: 同 AC1
- AC4: 加密请求的所有响应（含下游抛异常、过滤器写错误）都被加密且 AAD 绑定 nonce；白名单明文。验证: 同 AC1
- AC5: enabled=false 时行为与无加密一致；prod 未配签名私钥启动失败。验证: 同 AC1
- AC6: 编译与全链：`mvn -q -o -DskipTests compile`。验证: athena run --covers AC6 -- mvn -q -o -DskipTests compile
- AC7: 运行时：与前端 x-1 联调，浏览器 Network 中业务接口载荷为密文，功能全通。

## 允许写集
quantum-common/quantum-common-security/**、quantum-common/quantum-common-framework/**（ResultCode 新码）、quantum-common/quantum-common-cache/**（key 注册）、quantum-server/src/main/resources/application*.yml（仅 security.crypto 非密钥项）、quantum-server/src/test/**

## 不做
密钥轮换自动化；MCP 链加密。
