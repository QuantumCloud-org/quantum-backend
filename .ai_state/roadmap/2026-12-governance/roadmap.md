---
roadmap: "2026-12-governance"
created: "2026-12-01"
req: "requirements/governance-2026-12.md"
---
# Roadmap — 2026-12 全栈治理

## 为什么这样切
按「可独立验收 + 写集尽量不相交」切；P0 修复先行，约束（ArchUnit / eslint 边界）早立，依赖升级殿后便于回溯。

## 依赖与波次
| 波 | 后端 | 前端 |
|---|---|---|
| 1 | be-1-p0-fixes, be-8-pool-secrets, x-2-transport-be | fe-1-errors, fe-4-config-ci, fe-8-motion |
| 2 | be-7-schema-flyway, be-2-arch-rules | fe-2-boundaries, fe-6-modern-web |
| 3 | be-3-dedupe, be-6-sql | fe-3-page-unify, fe-7-perf |
| 4 | x-1-e2e-crypto-be, be-4-hutool | x-1-e2e-crypto-fe, x-2-transport-fe |
| 5 | be-5-jdk25, be-9-deps, be-10-ledger | fe-5-deps-upstream |
会话末：两仓全量 + Fable 整体审查。写者/审查全部 Opus（用户 2026-12-01）。

## 风险
- DataScope 生效改变非管理员可见数据（D1 已裁定）。
- schema 修正直接改 init.sql，用空库全量执行验证（无线上库，不做迁移）。
- E2E 加密跨仓契约：信封格式以后端 x-1 design 为准，前端跟随。
