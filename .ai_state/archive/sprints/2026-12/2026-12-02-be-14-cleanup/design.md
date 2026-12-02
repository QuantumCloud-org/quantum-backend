---
sprint: "2026-12-02-be-14-cleanup"
path: "Refactor"
created: "2026-12-02"
req: ""
roadmap: "2026-12-governance"
item: "be-14-cleanup"
base_commit: "e1dc15a"
review_ignore: []
---

# Design — 收尾清理：全量基线后删除全部测试与测试依赖、清理死代码与 .ai_state、过度与看不懂的注释清理（D26）

## 背景

会话末 Opus 整体审查 PASS-WITH-FIXES（3 P1：日志按 ID 无数据范围、角色按 ID 无归属校验、文件去重返回他人记录；2 P2：nonce TTL 无余量、转发头多跳）；用户 2026-12-02 定 D27 范围=审查标 yes 项；D26 收尾清理（含注释清理）。

## 方案

- 阶段 A（修复 + D27）：
  - 操作日志详情/删除、登录日志删除按 ID 走数据范围（不可见 → 404/无权限，批量删除只删可见行）。
  - 角色 `/{id}`、`/{id}/menus`、`/{id}/depts`、update/changeStatus/dataScope/delete 按与 list 相同的数据范围校验归属；`/all` 同样过滤。
  - 文件去重：只共享物理对象，每次上传/秒传为当前用户新建元数据行（自己的 uploadBy/deptId/原文件名），删除按引用计数决定是否删物理对象。
  - nonce TTL 由时钟偏差推导（2×偏差 + 余量）；TrustedForwardedProtoFilter 多跳逗号值取第一个、解析失败按非 secure 处理。
  - D27 配置化（带当前值默认，单一 @ConfigurationProperties 来源，不散落 @Value）：密码长度只用 security.password-*（删 DTO @Size）；JSON 请求体上限（密文上限由其推导）；E2E 时钟偏差；审计/登录审计线程池；RustFS 调用/单次尝试超时；慢 SQL 阈值；本地缓存与 nonce 缓存容量；按 cacheName 的缓存容量与 TTL；MCP 当前用户缓存 TTL/容量；日志默认查询范围天数。
- 阶段 B（D26）：全量基线留证后删除全部测试与测试依赖、surefire 配置；过度与看不懂的注释清理；athena tidy。
- 备选：D27 全部可选项 —— 用户否。

## 验收标准

- AC1: 删除测试前 mvn test 全量通过并留证。验证: athena run --covers AC1 -- mvn -q -o test
- AC2: 无 src/test，无测试依赖与 surefire 配置。验证: athena run --covers AC2 -- mvn -q -o -DskipTests package
- AC3: mvn -DskipTests package 成功。验证: athena run --covers AC3 -- mvn -q -o -DskipTests package
- AC4: 阶段 A 缺陷各有先红后绿测试，D27 配置绑定有默认值测试。验证: athena run --covers AC4 -- mvn -q -o test
- AC5: 注释清理后无复述代码、变更历史、sprint/刀号/内部代号注释；athena tidy 完成。验证: athena run --covers AC5 -- mvn -q -o -DskipTests package

## 允许写集

quantum-*/src/main/**、quantum-*/src/test/**（阶段 B 删除）、各 pom.xml、application*.yml、deploy/init.sql（仅如需列）、README.md、.ai_state/**

## 不做

前端改动；D27 可选项；PageQuery 上限配置化。
