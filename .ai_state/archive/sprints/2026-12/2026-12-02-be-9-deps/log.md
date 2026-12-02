# Log — 2026-12-02-be-9-deps

- 2026-12-02 start: path=Refactor item=be-9-deps

## 2026-12-02 impl 交回 + 运行时
- 写集：根 pom（parent 4.2.0、补丁、删与 BOM 相等覆盖；tomcat/postgresql/netty/jackson/native 高于 BOM 保留并注释删除条件）、application.yml forwarded 键迁移、ConfigBindingContractTest、RequestConcurrencyProperties + 两个测试。
- 决策：写者按原 design 删了高于 BOM 的 Jackson/Netty 覆盖（会降级 3.3.0→3.1.8、4.2.21→4.2.20）；主 agent 撤回并修订 design（da576f5）。
- AC1 / AC2+AC3 / AC4：athena run 证据 962e773f409d / 8c7e1b699e41 / 325e35add553。
- AC5（运行时，athena run 不收 curl）：jar 横幅 Spring Boot v4.2.0、日志 0 ERROR；/actuator/health UP；swagger-ui 200、/v3/api-docs 200；/auth/captcha 返回 image；浏览器 :5199 登录页 /crypto/server-key 200、/crypto/handshake 200。
- AC3 覆盖清单：删（=BOM）hikaricp 7.1.0、caffeine 3.3.1（含 dependencyManagement 条目）、maven-compiler-plugin 3.16.0；留（>BOM，注释删除条件）tomcat 11.0.29（CVE）、postgresql 42.7.15、netty 4.2.21、jackson 3.3.0 / 2.23.0、native-build-tools 1.1.19。
- AC1 例外：versions:display-parent-updates / display-property-updates（写者联网跑）无落后项；tomcat.version 不在报告内，手查 Central 11.0.29 为最新；跨主版本不升（无更新主版本稳定版）。
- review PASS（3 个 P3）：log 清单已补；RequestConcurrencyPropertiesTest 根因断言随 D26 删测试作废；TrustedForwardedProtoFilter Javadoc 旧键名并入 be-10。
- 2026-12-02 review ccca4f0c: PASS (3 findings)
- 2026-12-02 shipped (evidence 325e35add553, review ccca4f0c-5d4a-47e3-94c2-9bea4497cc6a)
