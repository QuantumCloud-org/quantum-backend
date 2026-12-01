package com.alpha.server;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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
}
