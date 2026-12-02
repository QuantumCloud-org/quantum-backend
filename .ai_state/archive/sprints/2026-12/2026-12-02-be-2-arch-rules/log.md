# Log — 2026-12-02-be-2-arch-rules

- 2026-12-02 start: path=Refactor item=be-2-arch-rules

## 2026-12-02 collect + runtime (AC5)
- rebase+ff 合入 5 commit（含追加 AC6 上传策略接口 + multipart 单一来源、AC7 导入导出行数配置化）
- 真实 jar 以 dev 启动 UP；/v3/api-docs 200（OpenAPI 配置迁到 server 后仍生效）
- 越写集（接受）：biz 测试因构造参数变化机械补参；biz 声明 springdoc-openapi-starter-common 仅为注解
- 契约：policy 白名单为空 → 不限扩展名（前端 fe-12 同步处理）
- 2026-12-02 review 3f4ccde2: CONCERNS (4 findings)
- review CONCERNS → d2af9d3（policy 与上传校验共用规范化，policy 增 forbiddenExtensions，不再从 allowed 过滤）、aa9620e（行数上限 @Min/@Max + 溢出安全）、f17ec75（max-request-size ≥ max-file-size 断言）
- 2026-12-02 review 54bea22c: PASS (1 findings)
- AC5 运行时：f17ec75 构建 jar 以 dev 启动 UP
- 2026-12-02 shipped (evidence 25102bc385e9, review 54bea22c-b604-48ab-a142-521fc01e74a3)
