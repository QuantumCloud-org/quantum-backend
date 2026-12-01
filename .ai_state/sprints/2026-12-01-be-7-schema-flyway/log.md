# Log — 2026-12-01-be-7-schema-flyway

- 2026-12-01 start: path=System item=be-7-schema-flyway

## 2026-12-01 collect
- ff 合入 10 commit（含主 agent 清理 init.sql 的 Navicat 头（内网 IP/库名）与开发者 oper_log 种子）
- S7 workerId 未做：Flex 1.11.8 SnowFlakeIDKeyGenerator 不读配置，转 be-8 AC3
- md5 列为原有列且被写入，保留；be-12 AC5 删除
- SysDeptServiceImpl.selectDeptTree 无上下文 NPE（仍拒绝，不泄露）→ be-11 AC6
- AC7 待用户导入新 init.sql 后运行时验证
- 2026-12-01 review 40a71ddf: PASS (2 findings)
- 2026-12-01 paused at impl (head 98483c9956141ac58eab5ce6ed05f60979a2d7ae): resume when 用户导入新 init.sql 到开发库后做 AC7 运行时验证
