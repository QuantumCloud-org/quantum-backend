# Log — 2026-12-01-be-12-file-dedupe

- 2026-12-01 start: path=Feature item=be-12-file-dedupe
- 2026-12-01 paused at impl (head 2b81232dd67d495f1bed569c569f6d3324b383c5): resume when be-7 ship 后立即恢复
- 2026-12-01 resumed at impl (head 2b81232dd67d495f1bed569c569f6d3324b383c5)

## 2026-12-01 collect
- rebase+ff 合入 5 commit（含补修 a15ef57 复用副本 FOR UPDATE 行锁，关闭"复用中被删"竞态；commit 信息已改为 type(scope)）
- AC3 无需改代码（be-1/be-7 已是引用计数删除），补 5 个用例
- 接口契约（fe-9 用）：GET /system/file/check?sha256&size → Result<Boolean>；POST /system/file/instant {sha256,size,originalName,bizType?,bizId?} → Result<SysFile>，未命中 HTTP 404/业务码 404；权限 system:file:upload；仅当前用户数据范围内命中
- 已知：sha256 为 null 时 eq 被忽略（现无调用方）；接口层无 MockMvc 集成测试；行锁并发效果需真实 PG
- 2026-12-01 review a8725228: CONCERNS (4 findings)
- 2026-12-01 shipped (evidence 92b9ed02d860, review a8725228-0825-4c13-ac1e-b7320bb106bb)
