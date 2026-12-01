# Log — 2026-12-01-x-1-e2e-crypto-be

- 2026-12-01 start: path=System item=x-1-e2e-crypto-be

## 2026-12-01 collect
- rebase+ff 合入 7 commit（含 a6b0cc3 白名单补 /swagger-ui.html、/webjars/**、/favicon.ico）
- 主 agent 接受的协议解释：握手响应包 Result（data 内 {v,kid,serverPub,salt,expiresIn,sig}）；base64 标准带填充（kid 为 base64url 无填充 22 字符）；clientPub/nonce/iv 长度 65/16/12；X-Device-Id 必带且 `[A-Za-z0-9_.:-]{1,128}`；有 body 必须 Content-Type application/json 且恰为 {"ct":...}；空 body 按无 body 走 X-E2E-Ct；AAD 用原始未解码 URI 去 context-path + `?` + 原始 query（空 query 不加 `?`）；校验顺序 格式→kid(40011)→设备→时间窗→GCM→nonce（通过后才登记）；HEAD/204/304/1xx 无 body 但带 X-E2E:1；sendError/未捕获异常改写为加密 Result；密文 >3MB 明文 413；握手按 IP 30 次/分钟，超限 429；/crypto/server-key prod 404
- 过滤链：Cors → E2eCryptoFilter → Logout → TokenAuth → PasswordChangeRequired → RateLimit → RequestWrapper → RepeatSubmit → …；MCP 链不经过
- **部署前置**：prod 必须注入 SECURITY_CRYPTO_SIGNING_PRIVATE_KEY（P-256 PKCS#8 base64），公钥给前端 pin；prod 开启而未配置 → 启动失败
- **联调注意**：本地 18080 仍为旧 jar；前端 x-1 合入前若重启后端须加 --security.crypto.enabled=false，否则现有前端全部 40012
- 跨语言向量：见 quantum-common-security/src/test/java/com/alpha/security/crypto/E2eVectorTest.java（Node WebCrypto 已独立复算一致），前端一致性测试以该文件常量为唯一来源
- AC7 待前端 x-1 联调
- 2026-12-01 review ab713898: PASS (5 findings)
- 2026-12-01 paused at impl (head a6b0cc345e3843859c637f332303cfa96085eab0): resume when 前端 x-1 合入后浏览器联调 AC7
