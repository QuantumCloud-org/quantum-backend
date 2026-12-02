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
- 2026-12-02 resumed at impl (head eb347e79eb0770e4f9e195db39ec973376d1042d)

## 2026-12-02 runtime-verify（浏览器联调，Playwright Chromium）
- 环境：main 构建，后端加密开启（dev 临时签名密钥 + /crypto/server-key TOFU），启动参数关验证码、追加 CORS 源 localhost:5199（5173 被用户另一项目占用）；前端 vite.config.local.ts 代理
- 发现并修复：HandshakeResponse.expiresIn 为 long，被全局 JacksonConfig 序列化为字符串 "1800"，前端拒绝握手 → 39d2b73 改 int + 守卫测试（两端单测各用自己的序列化器，仅运行时可见）
- 结果：handshake 200 且验签通过；POST /auth/login 请求体为 {"ct":...}+X-E2E-Kid/Ts/Nonce/Iv，响应 X-E2E:1 密文；GET /auth/info 带 X-E2E-Ct，响应密文；refresh 401 错误响应同样加密；明文请求业务接口 → 40012
- 强制改密：登录后跳 /change-password、无侧栏；直接访问 /system/user 被重定向回改密页（未实际改密，用户要求暂不改）
- 2026-12-02 review 3e74c710: CONCERNS (2 findings)
- 复审 CONCERNS（P2：业务 CRUD 运行时未走到，因 admin 待改密）→ 记债，随用户改密后的联调一起补：带 query 的列表 GET、一次 PUT/DELETE、一次导出下载
- 2026-12-02 shipped (evidence ad2fe258d8d1, review 3e74c710-fb16-493e-b49e-04bf848015c6)
