# 交接 — 2026-12-01 会话（2026-12 全栈治理）

需求：`.ai_state/requirements/governance-2026-12.md`（D1–D26）；roadmap：`.ai_state/roadmap/2026-12-governance/items.yaml`（两仓各一份）。执行者：本会话全用 Opus（写者 + 每刀独立 review）；会话末整体审查也用 Opus（D24）。

## 已完成（ship）
| 前端 | 后端 |
|---|---|
| fe-1 错误处理、fe-8 动效、fe-2 边界 lint、fe-4 env/包名、fe-6 Modern Web、fe-9 秒传、fe-3 页面统一、fe-7 性能+React Compiler | be-1 P0、be-7 init.sql、be-11 数据范围、be-12 文件去重、be-15 文件/改密加固、be-3 去重收敛、x-2 传输加固 |

## 暂停（代码+review 已过，待运行时验证）
| sprint | 恢复条件 |
|---|---|
| be-13 首次改密 / fe-10 改密页 | 用户在页面上用 admin 完成一次强制改密（新 init.sql 已导入；用户 2026-12-01 暂不改密） |
| ~~x-1 后端 E2E~~ | 已 ship（2026-12-02 浏览器联调认证链路通过，CRUD 联调见下行） |
| 联调同批 | 秒传二次上传命中、操作日志写入 oper_user_id/dept_id、加密通道下业务 CRUD（带 query 列表、PUT/DELETE、导出下载；x-1 复审 P2）、SHOW timezone/statement_timeout/application_name（be-8 AC6） |

## 下一步（按序）
1. 前端 x-1-e2e-crypto-fe：协议与跨语言向量以后端 `sprints/2026-12-01-x-1-e2e-crypto-be`（归档后在 archive）log 与 `E2eVectorTest.java` 为唯一来源
2. 前端 x-2-transport-fe：CSP（含 wasm-unsafe-eval、worker-src self、无外链）
3. be-8 连接池/PG 参数/雪花 workerId（+ x-2 review：nonce 独立缓存加安全上限；TrustedForwardedProtoFilter 补 getRequestURL/getServerPort）
4. be-6 SQL、be-2 pom 依赖、be-4 去 Hutool、be-5 JDK25 写法+虚拟线程、be-9 Boot 4.2.0、fe-5 依赖升级、be-10 记账
5. 收尾：两仓根全量 + 整体审查（Opus）→ fe-11 / be-14 清理（D26：全量基线后删除全部测试、tsconfig 合并单一、.ai_state tidy）→ 推送前问用户

## 本地环境
- 后端：GraalVM JDK 25 + Maven 3.9.14（见 memory backend-toolchain）；dev 文件存储 /opt/application 本机不可写，联调加 `--file.local.base-path=/tmp/qfiles`
- 前端联调：主仓未跟踪 `vite.config.local.ts`（已 git exclude）把 /api 代理到 localhost:18080
- 服务已全部停止（用户要求不占性能，仅测试时启动）
- 用户本地未提交：后端 application-dev.yml 一处 password（不要提交、不要改）
- 待用户：GraalVM 升级到最新 25.0.x（D12）

---
# Queue

执行序（只排顺序与裁定来源，不复述状态；状态看 `athena status`）。

