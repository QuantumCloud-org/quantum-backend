---
sprint: "2026-12-02-be-10-ledger"
path: "Quick"
created: "2026-12-02"
req: ""
roadmap: "2026-12-governance"
item: "be-10-ledger"
base_commit: "1a7c19d"
review_ignore: []
---

# Design — 记账：关停滞 sprint、迁 10.2.1、文档同步

## 背景

.ai_state 仍是 9.9.0 schema，hot 层堆着 13 个 2026-07 的未 ship sprint；架构档停在 2026-11-18，未反映 2026-12-governance 已 ship 的改动。

## 方案

- `athena migrate --to 10.1` 迁 schema（已在 1a7c19d）；13 个过期 sprint 逐个 drop 归档（缺 design 的补 paused frontmatter 后 drop）。
- 同步 architecture/ARCHITECTURE.md、auth-security.md；修 be-9 review P3：TrustedForwardedProtoFilter Javadoc 旧键名。
- 备选：手工 git mv 进 archive —— 绕过 athena 状态机，否。

## 验收标准

- AC1: hot 层只剩本 sprint；架构档含 E2E 协议与 Boot 4.2 运行时。验证: athena run --covers AC1 -- grep -F -q 'archive/sprints/2026-12/2026-07-07-quantum-mcp-s3-preflight-design' docs/ai-sprint-design.md（hot 层与架构档另见 athena status / log）
- AC2: 改注释后安全模块在新装 JDK 上编译通过。验证: athena run --covers AC2 -- mvn -q -o -DskipTests package

## 允许写集

.ai_state/**、docs/ai-sprint-design.md、TrustedForwardedProtoFilter.java（仅注释）

## 不做

测试删除、注释大清理（归 be-14 / D26）。
