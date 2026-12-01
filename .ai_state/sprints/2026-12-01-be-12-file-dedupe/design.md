---
sprint: "2026-12-01-be-12-file-dedupe"
path: "Feature"
created: "2026-12-01"
req: "requirements/governance-2026-12.md"
roadmap: "2026-12-governance"
item: "be-12-file-dedupe"
base_commit: "2b81232"
review_ignore: []
status: "active"
resume_when: "be-7 ship 后立即恢复"
paused_stage: "impl"
---

# Design — 文件 SHA-256 去重 + 秒传（D16）

## 背景
D16：判重依据 SHA-256 + size，同内容只存一份，引用计数删除，前端秒传。现状：Local/Rustfs 存储在写入时流式算 MD5（LocalFileStorageServiceImpl:45、RustfsFileStorageServiceImpl:85）写入 FileInfo.md5 → SysFile.md5；schema 已有 sys_file.sha256（be-7）与旧 md5 列。

## 方案
- 存储层：流式摘要 MD5 → SHA-256（JDK MessageDigest + HexFormat，去 hutool DigestUtil），FileInfo.md5 → sha256；SysFile.md5 → sha256；init.sql 删 md5 列与 idx_sys_file_md5。
- 上传判重（服务端为准）：存储写入后得到 sha256+size；若存在存活行（deleted=0）同 sha256+size：
  - 同 biz_type+biz_id → 删除刚写入的对象，直接返回已有记录；
  - 否则 → 删除刚写入的对象，新建一行复用已有 file_path / storage_name / bucket / url。
  并发：同内容并发上传可能各存一份，可接受（后续上传会收敛），不加分布式锁。
- 引用计数删除：删除记录（含 deleteByIds / deleteByPath）后，仅当无其他存活行引用同 file_path 时删除物理对象（afterCommit 执行，沿用现有补偿时机）。
- 秒传：`GET /system/file/check?sha256=&size=` 返回是否命中；`POST /system/file/instant` {sha256,size,originalName,bizType,bizId} 命中则按上面规则建行，未命中 404 语义（业务码）。**命中范围限定在当前用户数据范围内可见的文件**（经 @DataScope，dept_id/create_by），防止仅凭哈希获取他人文件。权限同 upload。
- 备选：客户端先传哈希、服务端信任哈希直接建行。否决：哈希不可验证，任意人可声称持有内容；故秒传仅在可见范围内命中。

## 验收标准
- AC1: 上传后 sys_file.sha256 为内容 SHA-256（小写 hex）；无 MD5 计算与 md5 列/字段。验证: athena run --covers AC1 -- mvn -q -o -pl quantum-common/quantum-common-file,quantum-biz-system,quantum-server -am test -Dtest='*FileStorageService*Test,SysFileServiceImplTest,InitSqlContractTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC2: 同内容重复上传不新增物理对象；同 biz 返回原记录；不同 biz 新行复用 file_path。验证: athena run --covers AC2,AC3,AC4 -- mvn -q -o -pl quantum-biz-system -am test -Dtest='SysFileServiceImplTest,SysFileDedupeTest' -Dsurefire.failIfNoSpecifiedTests=false
- AC3: 删除仅在无其他存活引用时删物理对象。验证: 同 AC2
- AC4: check/instant 只在当前用户可见范围内命中；不可见文件的哈希返回未命中。验证: 同 AC2
- AC5: 编译。验证: athena run --covers AC5 -- mvn -q -o -DskipTests compile

## 允许写集
quantum-common/quantum-common-file/**、quantum-biz-system/**、deploy/init.sql、quantum-server/src/test/**

## 不做
前端秒传（fe-9）；分片上传。
