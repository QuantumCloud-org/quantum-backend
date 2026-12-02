---
req: governance-2026-12
created: 2026-12-01
repos: [quantum-front, quantum-backend]
status: confirmed
---
# 2026-12 全栈治理：降熵 / 现代化 / E2E 加密 / 动效

## 原始动机（用户 2026-12-01）
- 对照 satnaing/shadcn-admin 更新前端组件与基础包；quantum-backend 同步做同类检查。
- 架构降熵：SSOT、单一标准实现、深模块、高内聚低耦合、变更局部性、删除优先、可机检约束（用户贴入的治理纲要）。
- 前后端 E2E 加密（前端 API 层 ↔ 后端网关=Spring Security 过滤链）+ 传输加密。
- 剔除过期写法：后端 JDK 25 写法（构建 JDK：GraalVM 25，见 memory backend-toolchain）；前端按 Chrome Modern Web Guidance 1.0 + `modern-web-guidance legacy-scan`。
- SQL 优化；前端按钮 / 点击动效与阻尼感。
- 执行者：本会话全部用 Opus（用户 2026-12-01 裁定，不用 codex；review 用独立 Opus 实例）。

## 已裁定（用户 2026-12-01「好的」= 全部按推荐）
| # | 裁定 |
|---|---|
| D1 | 修 DataScope 失效；非管理员可见数据收窄属预期行为 |
| D2 | ~~引入 Flyway~~ 作废（用户 2026-12-01：本项目是基础开发框架，无线上库，不做迁移）。`deploy/init.sql` 为唯一 schema 源，结构修正直接改 init.sql；migrations/ 并入后删除 |
| D3 | 先 JDBC `options=-c TimeZone=Asia/Shanghai` 固定时区；timestamptz 延后 |
| D4 | 只在关联表（user_role / role_menu）加 FK |
| D5 | 保留显式 `Result`，删 ResponseAdvice 自动包装 |
| D6 | 前端 env 文件改 Vite 标准名 + loadEnv |
| D7 | ~~前端 CI~~ 作废（用户 2026-12-01：不加 CI，检查手动执行） |
| D8 | ~~凭证外部化~~ 作废（用户 2026-12-01：dev 明文凭证先保持现状） |
| D9 | 开 React Compiler（单刀） |
| D10 | 开虚拟线程；审计池保持有界 |
| D11 | Spring Boot 4.1.2 → 4.2.0 |
| D12 | GraalVM 25.0.0 → 最新 25.0.x 由用户本机安装（用户 2026-12-02 已在安装） |
| D13 | 不做：radix-ui 统一包、TS 7、vitest browser |
| D14 | ~~a 方案~~ 被 D15 取代： 角色列表按数据范围过滤（用户 2026-12-01）：采用 be-1 已实现的「创建人在可见用户范围内」；/role/all 分配下拉不过滤；日志按用户名关联可见用户（Q2 维持） |
| D15 | 数据范围按「部门 + 角色」：范围只由角色决定（删 sys_user.data_scope）；数据归属统一为 dept_id + create_by；sys_role / sys_file 加 dept_id（用户 2026-12-01 选 c，取代 D14 的 a 方案） |
| D16 | 文件去重（用户 2026-12-01 改用 SHA-256，取代 MD5）：服务端为准（流式 SHA-256 + size 判重，同内容只存一份，引用计数删除）；前端上传前算 SHA-256 秒传（用户 2026-12-01） |
| D17 | 操作日志加 dept_id（写入时取操作人当时部门）按统一规则过滤；登录日志维持按用户名 |
| D18 | 删除未使用的 sys_config 表 |
| D19 | 新增首次登录强制改密 + 自助改密（be-13 / fe-10） |
| D20 | timestamptz 不做，维持 D3（JDBC 固定时区） |
| D21 | E2E 加密 dev 默认开启，配置开关可关 |
| D22 | ~~后端 CI~~ 作废（用户 2026-12-01：不加 CI，检查手动执行） |
| D23 | 演示页（sign-up/otp/forgot-password/dashboard 随机数据）保留并标注为示例，并入 fe-4 |
| D24 | 会话末整体审查用 Opus（用户本会话全用 Opus） |
| D25 | package.json 名改 quantum-front（fe-4） |
| D26 | 本轮全部调整完成后删除两仓全部测试（用户 2026-12-01）：之前各刀照常先写测试验证；收尾 cleanup 刀先跑全量做最终基线再删；tsconfig 合并为单一 tsconfig.json；be-2 不引入 ArchUnit；注释清理（用户 2026-12-02）：删除过度注释（复述代码、变更历史、无 issue 的 TODO、注释掉的代码、过长的过程叙述）与看不懂的注释（含义不清、指向已不存在的 sprint/刀号/内部代号）；保留并精简必要注释（公开 API 文档、非显然原因、兼容 hack 的删除条件、安全约束） |
| D27 | 阈值类值（上传大小/允许类型、导入导出行数等）只在后端配置定义；前端不写死、界面不展示，超限由后端拦截并返回提示；前端经 GET /system/file/policy 读取上传策略（用户 2026-12-02） |
| D28 | 全局日历/时间控件统一为 shadcn Calendar（react-day-picker + date-fns，用户 2026-12-02 批准安装）与共享 DatePicker/DateRangePicker，禁用原生 date/time 输入 |
| D29 | 全局入参 XSS 剥离默认关闭（security.xss-enabled=false）：防线为前端输出转义（React，无 dangerouslySetInnerHTML）+ CSP；XssCleaner 保留为需渲染 HTML 字段的显式工具（用户 2026-12-02 选 B，因标签剥离两次被绕过且损伤正常文本） |

## E2E 加密方案（X-1）
- 握手：ECDH P-256（WebCrypto）→ HKDF → AES-256-GCM 会话密钥；后端存 Redis 绑定登录会话；前端仅内存，每标签页各自握手。
- 载荷：请求/响应体 JSON 信封 `{v, kid, iv, ct}`；每次发送（含 401 重放、409 重试）重新生成 nonce/IV。
- 防重放：nonce + 时间戳，Redis setIfAbsent；窗口容纳 15s 超时 + 时钟偏差。
- 后端：`CryptoFilter` 置于 RequestWrapperFilter 之前（RateLimit 之后）；解密后明文下传；响应在过滤器层统一加密（覆盖 GlobalExceptionHandler ResponseEntity / ServletJsonWriter / 认证鉴权 handler / /error）。
- GET：query 不加密，method+path+query 入 AAD。
- 白名单：文件 upload/batch/download/preview、user import/export、/mcp/**、/oauth/**、/.well-known/**、/actuator/**、swagger、/error、握手端点。
- 登录 / refresh：先握手再加密。
- 开关 `security.crypto.enabled`：默认开（含 dev，D21），调试可关；解密失败专用错误码 → 前端重新握手，不与 401 混用。

## 传输加固（X-2）
forward-headers-strategy 使 HSTS 生效；SPA CSP + 字体自托管；refresh cookie 默认 Secure；MCP issuer https；删 X-XSS-Protection，加 Referrer-Policy / Permissions-Policy。

## 扫描发现（证据见各 roadmap item 的 design；扫描日 2026-12-01）
### P0
- P0-1 DataScope 未生效：`applyDataScope` 仅测试调用（DataPermissionInterceptor.java）。
- P0-2 上传事务包住存储 IO 占连接（SysFileServiceImpl.java:44）。
- P0-3 软删除 vs 全局唯一约束（init.sql:668,742,772）。
- P0-4 部门子树空集合 IN 丢条件（SysUserServiceImpl.java:489，待实测）。
- P0-5 ancestors REPLACE 子串误伤 + contains 祖先误判（SysDeptMapper.xml:52、SysDeptServiceImpl.java:115）。
- P0-6 @CacheEvict 先于提交（SysDictType/DataServiceImpl）；部门变更不刷在线用户 deptIds。
- P0-7 前端读 `data.msg`，后端字段是 `message`（oper-log/index.tsx:143 等 4 处）。
- P0-8 登录密码明文提交（X-1 解决）。

### 刀单
见 `.ai_state/roadmap/2026-12-governance/items.yaml`（前端仓与后端仓各一份）。

## 用户视角验收
- P0 全部有回归测试证明修复。
- 关键架构规则有自动化检查（ArchUnit / eslint no-restricted-imports，手动执行，无 CI）。
- 打开加密后浏览器 Network 面板业务接口载荷为密文，功能全通；文件与 MCP 不受影响。
- 按钮按压有阻尼回弹；系统开启「减少动态效果」时动效关闭。
- 现有功能、数据兼容与对外契约保持。

- 2026-12-02 用户：运行时联调项由用户空闲时自测，主 agent 不再记录待测项；工作做完即推送。
