package com.alpha.server;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * deploy/init.sql 是唯一 schema 源（无迁移），这里对其文本做契约断言，防止结构回退。
 */
class InitSqlContractTest {

    private static final Path DEPLOY = Path.of("..", "deploy");

    private static String initSql() throws IOException {
        return Files.readString(DEPLOY.resolve("init.sql"));
    }

    @Test
    void migrationsDirectoryIsGoneBecauseInitSqlIsTheOnlySchemaSource() {
        assertThat(DEPLOY.resolve("migrations")).doesNotExist();
    }

    @Test
    void initSqlKeepsTheColumnsTheOldMigrationAdded() throws IOException {
        String sql = initSql();
        assertThat(sql).containsPattern("CREATE TABLE \"public\".\"sys_user\" \\([^;]*\"login_location\" varchar\\(255\\)");
        assertThat(sql).containsPattern("CREATE TABLE \"public\".\"sys_dict_type\" \\([^;]*\"business\" varchar\\(40\\)[^,]*DEFAULT 'admin'");
    }

    @Test
    void initSqlHasNoSysConfigTable() throws IOException {
        assertThat(initSql()).doesNotContain("sys_config");
    }

    @Test
    void initSqlDoesNotPinTableOwner() throws IOException {
        assertThat(initSql()).doesNotContain("OWNER TO");
    }

    @Test
    void uniquenessIgnoresSoftDeletedRows() throws IOException {
        String sql = initSql();
        assertPartialUnique(sql, "sys_user", "\"username\"", "");
        assertPartialUnique(sql, "sys_role", "\"role_key\"", "");
        assertPartialUnique(sql, "sys_role", "\"role_name\"", "");
        assertPartialUnique(sql, "sys_dict_type", "\"dict_type\"", "");
        assertPartialUnique(sql, "sys_menu", "\"parent_id\", \"menu_name\"", "");
        assertPartialUnique(sql, "sys_dept", "\"parent_id\", \"dept_name\"", "");
        assertPartialUnique(sql, "sys_user", "\"phone\"", " AND \"phone\" IS NOT NULL AND \"phone\" <> ''");
        assertPartialUnique(sql, "sys_user", "\"email\"", " AND \"email\" IS NOT NULL AND \"email\" <> ''");
    }

    @Test
    void noGlobalUniqueConstraintBlocksRecreatingSoftDeletedRows() throws IOException {
        assertThat(initSql()).doesNotContainPattern("ADD CONSTRAINT \"\\w+\" UNIQUE");
    }

    @Test
    void associationTablesCascadeFromBothSides() throws IOException {
        String sql = initSql();
        assertForeignKey(sql, "sys_user_role", "user_id", "sys_user");
        assertForeignKey(sql, "sys_user_role", "role_id", "sys_role");
        assertForeignKey(sql, "sys_role_menu", "role_id", "sys_role");
        assertForeignKey(sql, "sys_role_menu", "menu_id", "sys_menu");
        assertForeignKey(sql, "sys_role_dept", "role_id", "sys_role");
        assertForeignKey(sql, "sys_role_dept", "dept_id", "sys_dept");
    }

    @Test
    void referencedTablesDropWithCascadeSoReimportSucceeds() throws IOException {
        String sql = initSql();
        for (String table : List.of("sys_user", "sys_role", "sys_menu", "sys_dept")) {
            assertThat(sql).contains("DROP TABLE IF EXISTS \"public\".\"" + table + "\" CASCADE;");
        }
    }

    @Test
    void seedAssociationsPointAtExistingRows() throws IOException {
        String sql = initSql();
        Set<String> users = column(rows(sql, "sys_user"), "id");
        Set<String> roles = column(rows(sql, "sys_role"), "id");
        Set<String> menus = column(rows(sql, "sys_menu"), "id");
        Set<String> depts = column(rows(sql, "sys_dept"), "id");
        assertThat(users).containsAll(column(rows(sql, "sys_user_role"), "user_id"));
        assertThat(roles).containsAll(column(rows(sql, "sys_user_role"), "role_id"));
        assertThat(roles).containsAll(column(rows(sql, "sys_role_menu"), "role_id"));
        assertThat(menus).containsAll(column(rows(sql, "sys_role_menu"), "menu_id"));
        assertThat(roles).containsAll(column(rows(sql, "sys_role_dept"), "role_id"));
        assertThat(depts).containsAll(column(rows(sql, "sys_role_dept"), "dept_id"));
    }

    @Test
    void seedRowsSatisfyTheNewConstraints() throws IOException {
        String sql = initSql();
        assertNoDuplicateLiveRows(sql, "sys_user", "username");
        assertNoDuplicateLiveRows(sql, "sys_user", "phone");
        assertNoDuplicateLiveRows(sql, "sys_user", "email");
        assertNoDuplicateLiveRows(sql, "sys_role", "role_key");
        assertNoDuplicateLiveRows(sql, "sys_role", "role_name");
        assertNoDuplicateLiveRows(sql, "sys_dict_type", "dict_type");
        assertNoDuplicateLiveRows(sql, "sys_menu", "parent_id", "menu_name");
        assertNoDuplicateLiveRows(sql, "sys_dept", "parent_id", "dept_name");
        for (String table : tableBodies(sql).keySet()) {
            for (Map<String, String> row : rows(sql, table)) {
                for (String col : List.of("deleted", "version", "status", "create_time")) {
                    if (row.containsKey(col)) {
                        assertThat(row.get(col)).as(table + "." + col).isNotNull();
                    }
                }
            }
        }
    }

    @Test
    void auditColumnsAreNotNullWithDefault() throws IOException {
        Map<String, String> tables = tableBodies(initSql());
        assertThat(tables).isNotEmpty();
        tables.forEach((table, body) -> {
            for (String line : body.split("\n")) {
                String trimmed = line.trim();
                for (String col : List.of("deleted", "version", "status", "create_time")) {
                    if (trimmed.startsWith("\"" + col + "\" ")) {
                        assertThat(trimmed).as(table + "." + col).contains("NOT NULL").contains("DEFAULT");
                    }
                }
            }
        });
    }

    @Test
    void userLoginLocationDefaultsToEmpty() throws IOException {
        assertThat(tableBodies(initSql()).get("sys_user")).containsPattern("\"login_location\" varchar\\(255\\)[^,\\n]*DEFAULT ''");
    }

    @Test
    void lookupColumnsAreIndexed() throws IOException {
        String sql = initSql();
        assertIndexLeadsWith(sql, "sys_user_role", "role_id");
        assertIndexLeadsWith(sql, "sys_role_menu", "menu_id");
        assertIndexLeadsWith(sql, "sys_file", "file_path");
        assertThat(sql).containsPattern("CREATE UNIQUE INDEX \"\\w+\" ON \"public\".\"sys_user\" \\(\"phone\"\\)");
        assertThat(sql).containsPattern("CREATE UNIQUE INDEX \"\\w+\" ON \"public\".\"sys_user\" \\(\"email\"\\)");
    }

    @Test
    void lowSelectivityOperLogIndexesAreDropped() throws IOException {
        String sql = initSql();
        assertThat(sql).doesNotContain("idx_oper_log_status").doesNotContain("idx_oper_log_business");
    }

    @Test
    void seedDeptAncestorsFollowTheParentChain() throws IOException {
        List<Map<String, String>> depts = rows(initSql(), "sys_dept");
        Map<String, Map<String, String>> byId = new LinkedHashMap<>();
        depts.forEach(d -> byId.put(d.get("id"), d));
        assertThat(depts).isNotEmpty();
        for (Map<String, String> dept : depts) {
            String parentId = dept.get("parent_id");
            String expected;
            if ("0".equals(parentId)) {
                expected = "0";
            } else {
                assertThat(byId).as("parent of dept " + dept.get("id")).containsKey(parentId);
                expected = byId.get(parentId).get("ancestors") + "," + parentId;
            }
            assertThat(dept.get("ancestors")).as("ancestors of dept " + dept.get("id")).isEqualTo(expected);
        }
    }

    @Test
    void rolesAndFilesCarryAnOwningDept() throws IOException {
        String sql = initSql();
        Map<String, String> tables = tableBodies(sql);
        assertThat(tables.get("sys_role")).containsPattern("\"dept_id\" int8");
        assertThat(tables.get("sys_file")).containsPattern("\"dept_id\" int8");
        assertIndexLeadsWith(sql, "sys_role", "dept_id");
        assertIndexLeadsWith(sql, "sys_file", "dept_id");
    }

    @Test
    void operLogRecordsTheOperatorDeptButLoginLogDoesNot() throws IOException {
        String sql = initSql();
        Map<String, String> tables = tableBodies(sql);
        assertThat(tables.get("sys_oper_log")).containsPattern("\"dept_id\" int8");
        assertIndexLeadsWith(sql, "sys_oper_log", "dept_id");
        assertThat(tables.get("sys_login_log")).doesNotContain("dept_id");
    }

    @Test
    void operLogRecordsTheOperatorUserId() throws IOException {
        String sql = initSql();
        assertThat(tableBodies(sql).get("sys_oper_log")).containsPattern("\"oper_user_id\" int8");
        assertIndexLeadsWith(sql, "sys_oper_log", "oper_user_id");
    }

    @Test
    void seedRolesBelongToTheRootDept() throws IOException {
        String sql = initSql();
        Map<String, String> ancestorsById = new LinkedHashMap<>();
        rows(sql, "sys_dept").forEach(d -> ancestorsById.put(d.get("id"), d.get("ancestors")));
        List<Map<String, String>> roles = rows(sql, "sys_role");
        assertThat(roles).isNotEmpty();
        for (Map<String, String> role : roles) {
            assertThat(ancestorsById).as("dept of role " + role.get("id")).containsKey(role.get("dept_id"));
            assertThat(ancestorsById.get(role.get("dept_id"))).isEqualTo("0");
        }
    }

    @Test
    void fileSha256IsTheDedupKeyWithANonUniqueLiveRowIndex() throws IOException {
        String sql = initSql();
        assertThat(tableBodies(sql).get("sys_file")).containsPattern("\"sha256\" char\\(64\\)");
        assertThat(sql).containsPattern("CREATE INDEX \"\\w+\" ON \"public\".\"sys_file\" USING btree \\(\"sha256\"\\) WHERE \"deleted\" = 0;");
        assertThat(sql).doesNotContainPattern("CREATE UNIQUE INDEX \"\\w+\" ON \"public\".\"sys_file\"");
    }

    @Test
    void fileHasNoMd5BecauseSha256ReplacedIt() throws IOException {
        String sql = initSql();
        assertThat(tableBodies(sql).get("sys_file")).doesNotContain("md5");
        assertThat(sql).doesNotContain("\"sys_file\".\"md5\"").doesNotContain("idx_sys_file_md5");
    }

    @Test
    void userHasNoOwnDataScopeBecauseRolesAreTheOnlySource() throws IOException {
        String sql = initSql();
        assertThat(tableBodies(sql).get("sys_user")).doesNotContain("data_scope");
        assertThat(sql).doesNotContain("\"sys_user\".\"data_scope\"");
        assertThat(rows(sql, "sys_user")).isNotEmpty().allSatisfy(u -> assertThat(u).doesNotContainKey("data_scope"));
    }

    @Test
    void userCarriesAPasswordResetFlagDefaultingToOff() throws IOException {
        assertThat(tableBodies(initSql()).get("sys_user"))
                .containsPattern("\"pwd_reset_required\" int2 NOT NULL DEFAULT 0");
    }

    @Test
    void seedAdminMustChangeItsPasswordOnFirstLogin() throws IOException {
        assertThat(rows(initSql(), "sys_user"))
                .filteredOn(u -> "admin".equals(u.get("username")))
                .singleElement()
                .satisfies(u -> assertThat(u.get("pwd_reset_required")).isEqualTo("1"));
    }

    @Test
    void seedPasswordsCarryTheBcryptPrefixTheDelegatingEncoderRequires() throws IOException {
        assertThat(rows(initSql(), "sys_user")).isNotEmpty()
                .allSatisfy(u -> assertThat(u.get("password")).startsWith("{bcrypt}"));
    }

    private static void assertIndexLeadsWith(String sql, String table, String column) {
        String pattern = "CREATE INDEX \"\\w+\" ON \"public\".\"" + table + "\" USING btree \\(\\s*\"" + column + "\"";
        assertThat(sql).as(table + "." + column).containsPattern(pattern);
    }

    private static void assertPartialUnique(String sql, String table, String columns, String extraPredicate) {
        String pattern = "CREATE UNIQUE INDEX \"\\w+\" ON \"public\".\"" + table + "\" \\(" + Pattern.quote(columns)
                + "\\) WHERE \"deleted\" = 0" + Pattern.quote(extraPredicate) + ";";
        assertThat(sql).as(table + " " + columns).containsPattern(pattern);
    }

    private static void assertForeignKey(String sql, String table, String column, String target) {
        String pattern = "ALTER TABLE \"public\".\"" + table + "\" ADD CONSTRAINT \"\\w+\" FOREIGN KEY \\(\"" + column
                + "\"\\) REFERENCES \"public\".\"" + target + "\" \\(\"id\"\\) ON DELETE CASCADE;";
        assertThat(sql).as(table + "." + column).containsPattern(pattern);
    }

    private static void assertNoDuplicateLiveRows(String sql, String table, String... columns) {
        List<List<String>> keys = rows(sql, table).stream()
                .filter(r -> "0".equals(r.get("deleted")))
                .map(r -> Arrays.stream(columns).map(r::get).toList())
                .filter(k -> k.stream().allMatch(v -> v != null && !v.isEmpty()))
                .toList();
        assertThat(keys).as(table + " " + Arrays.toString(columns)).isNotEmpty().doesNotHaveDuplicates();
    }

    private static Map<String, String> tableBodies(String sql) {
        Map<String, String> tables = new LinkedHashMap<>();
        Matcher m = Pattern.compile("CREATE TABLE \"public\".\"(\\w+)\" \\((.*?)\\n\\)", Pattern.DOTALL).matcher(sql);
        while (m.find()) {
            tables.put(m.group(1), m.group(2));
        }
        return tables;
    }

    static List<Map<String, String>> rows(String sql, String table) {
        List<Map<String, String>> rows = new ArrayList<>();
        Matcher m = Pattern.compile("^INSERT INTO \"public\".\"" + table + "\" \\((.*?)\\) VALUES \\((.*)\\);$", Pattern.MULTILINE)
                .matcher(sql);
        while (m.find()) {
            List<String> names = Arrays.stream(m.group(1).split(",")).map(s -> s.trim().replace("\"", "")).toList();
            List<String> values = splitValues(m.group(2));
            assertThat(values).as(m.group()).hasSameSizeAs(names);
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < names.size(); i++) {
                row.put(names.get(i), values.get(i));
            }
            rows.add(row);
        }
        return rows;
    }

    /** 按逗号切分 VALUES，单引号内的逗号不切；'' 视为转义的单引号；返回去掉外层引号的值，NULL 为 null。 */
    private static List<String> splitValues(String values) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        boolean wasQuoted = false;
        for (int i = 0; i < values.length(); i++) {
            char c = values.charAt(i);
            if (quoted) {
                if (c == '\'' && i + 1 < values.length() && values.charAt(i + 1) == '\'') {
                    cur.append('\'');
                    i++;
                } else if (c == '\'') {
                    quoted = false;
                } else {
                    cur.append(c);
                }
            } else if (c == '\'') {
                cur.setLength(0);
                quoted = true;
                wasQuoted = true;
            } else if (c == ',') {
                out.add(finish(cur, wasQuoted));
                cur.setLength(0);
                wasQuoted = false;
            } else {
                cur.append(c);
            }
        }
        out.add(finish(cur, wasQuoted));
        return out;
    }

    private static String finish(StringBuilder cur, boolean wasQuoted) {
        String v = wasQuoted ? cur.toString() : cur.toString().trim();
        return !wasQuoted && "NULL".equals(v) ? null : v;
    }

    static Set<String> column(List<Map<String, String>> rows, String name) {
        return rows.stream().map(r -> r.get(name)).collect(Collectors.toSet());
    }
}
