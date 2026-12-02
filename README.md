# quantum-backend

基础开发脚手架的后端（Spring Boot 4、JDK 25、MyBatis-Flex、PostgreSQL、Redis / Redisson）。

## 模块

| 模块 | 职责 |
| --- | --- |
| `quantum-common/quantum-common-framework` | 统一返回 `Result`、异常、Jackson、通用工具 |
| `quantum-common/quantum-common-security` | 认证、权限、端到端加密过滤器、传输安全、限流与防重复提交 |
| `quantum-common/quantum-common-orm` | MyBatis-Flex 配置、数据权限（`@DataScope`）、雪花 ID |
| `quantum-common/quantum-common-cache` | 本地 / Redis 多级缓存、缓存 key 注册表（`CacheKeyConstant`） |
| `quantum-common/quantum-common-file` | 本地 / RustFS 文件存储、上传校验 |
| `quantum-common/quantum-common-logging` | 操作日志、访问追踪 |
| `quantum-biz-system` | 用户、角色、菜单、部门、字典、文件、日志、监控 |
| `quantum-mcp` | MCP 与 OAuth（默认关闭，`ai.mcp.enabled`） |
| `quantum-server` | 启动入口与配置文件 |

## 快速开始

1. 准备 JDK 25、Maven 3.9、PostgreSQL、Redis。
2. 建库后执行 `deploy/init.sql`（唯一 schema 来源，可重复导入，会重建全部表），步骤见 `deploy/init.md`。
3. 按本地环境修改 `quantum-server/src/main/resources/application-dev.yml` 中的数据源与 Redis。
4. 构建并启动：

```sh
mvn -DskipTests package
java -jar quantum-server/target/quantum-server.jar
```

默认端口 `8080`，默认 profile `dev`。种子管理员 `admin` 首次登录会被要求修改密码。

## 常用命令

| 命令 | 作用 |
| --- | --- |
| `mvn test` | 运行全部测试 |
| `mvn -pl <模块> -am test -Dtest=<类名>` | 运行指定模块的指定测试 |
| `mvn -DskipTests package` | 打包 |

## 关键配置

| 配置项 / 环境变量 | 说明 |
| --- | --- |
| `SECURITY_TOKEN_SECRET` | JWT 签名密钥（≥ 64 字符），生产必填 |
| `SECURITY_CRYPTO_SIGNING_PRIVATE_KEY` | 端到端加密签名私钥（P-256 PKCS#8，base64）。prod 开启加密而未配置时拒绝启动；非生产未配置时生成临时密钥 |
| `security.crypto.enabled` | 端到端加密开关，默认开启 |
| `security.xss-enabled` | 全局入参 XSS 剥离，默认关闭（依赖前端输出转义与 CSP）；需要渲染 HTML 的字段显式调用 `XssCleaner` |
| `SECURITY_CORS_ALLOWED_ORIGINS` | 允许跨域的前端源 |
| `security.trusted-proxies.cidrs` | 受信反向代理网段；只采信这些地址转发的 `X-Forwarded-*` |
| `security.refresh-cookie-path` | refresh cookie 路径，须与前端 API 前缀一致（prod 为 `/baseweb/auth`） |
| `file.upload.max-size` / `file.upload.allowed-extensions` / `forbidden-extensions` | 上传大小与类型，前端经 `GET /system/file/policy` 读取，是唯一来源 |
| `system.user.export-max-rows` / `import-max-rows` | 用户导出、导入行数上限 |
| `QUANTUM_ID_WORKER_ID` / `QUANTUM_ID_DATACENTER_ID` | 雪花 ID 节点号（0–31），多实例部署必须各不相同 |
| `APP_TIME_ZONE` | JVM 默认时区，默认 `Asia/Shanghai`（同时决定数据库会话时区） |
| `DB_USERNAME` / `DB_PASSWORD` / `REDIS_PASSWORD` / `RUSTFS_ACCESS_KEY` / `RUSTFS_SECRET_KEY` | 生产数据源与存储凭据 |

生成端到端加密签名密钥（私钥注入后端，公钥作为前端构建变量 `VITE_E2E_SERVER_PUBKEY`）：

```sh
openssl ecparam -name prime256v1 -genkey -noout -out key.pem
openssl pkcs8 -topk8 -nocrypt -in key.pem -outform DER | base64   # 私钥 → SECURITY_CRYPTO_SIGNING_PRIVATE_KEY
openssl ec -in key.pem -pubout -outform DER | base64              # 公钥 → VITE_E2E_SERVER_PUBKEY
```

## 部署

- 反向代理必须**覆盖**设置 `X-Forwarded-Proto $scheme` 与 `X-Forwarded-For $proxy_add_x_forwarded_for`，并把代理地址加入 `security.trusted-proxies.cidrs`；否则 HSTS 不会下发，客户端 IP 也无法识别。
- 浏览器访问前缀（如 `/baseweb`）由反向代理去掉后转发到后端，后端 context-path 为 `/`。
- 生产 profile 关闭 Swagger；`/actuator/health` 公开，其余 actuator 端点仅管理员可访问。
