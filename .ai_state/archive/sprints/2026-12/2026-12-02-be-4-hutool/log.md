# Log — 2026-12-02-be-4-hutool

- 2026-12-02 start: path=Refactor item=be-4-hutool

## 2026-12-02 collect + runtime (AC5)
- rebase+ff 合入 5 commit；hutool-all → hutool-captcha + hutool-http（5.8.48，core 仅传递）+ jsoup 1.24.1（MIT）
- UA 解析结论：仅用 UserAgentUtil，保留 hutool-http
- 统一扩展名规则 FileUtils.extensionOf（最后一个点之后、trim、小写；含 / 或 \ 视为无扩展名）；配置条目含点/空白启动失败
- 语义差异（接受）：isBlank 不再把 NBSP/全角空格/BOM 视为空白；IdUtil 改 SecureRandom；FileUtil.del 不再递归删目录
- XSS：jsoup 迭代清洗至稳定，修复旧正则可被 <<b>script> 拼回的绕过；行为变化：裸 "a<b" 截为 "a"
- 运行时：真实 jar dev 启动 UP，验证码（hutool-captcha）出图正常
- 2026-12-02 review 9e992416: REWORK (5 findings)
- REWORK 修复 d1b3277：XSS 改线性正则（possessive，最多 3 轮，剩余完整标签的 < 转义），不闭合的 < 原样保留，jsoup 移除；400KB 对抗输入 12–44ms；guard 增全限定名检查；delete javadoc
- 偏离（接受）：原用例 "<img src=x onerror=alert(1)"（不闭合）改为断言无完整标签而非清空——与"不闭合 < 原样保留"冲突，前端 React 转义输出，CSP 兜底
- 2026-12-02 review 34987741: REWORK (3 findings)
- D29（用户 2026-12-02 选 B 并明确授权主 agent 执行）9d539bf：security.xss-enabled 默认 false（SecurityProperties + application.yml），SecurityProperties 为唯一开关（JacksonConfig 不另读配置，ConfigBindingContractTest 守护）；XssCleaner 文档改为显式工具
- 运行时：真实 jar dev 启动 UP
- 2026-12-02 review f206c496: PASS (2 findings)
- 2026-12-02 shipped (evidence a8a45282601e, review f206c496-eef9-43a8-bdfb-91c8f4fbb32e)
