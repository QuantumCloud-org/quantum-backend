package com.alpha.system.mapper;

import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mapper SQL 契约：不用 SELECT * / 别名.*，按需列出列；查重类 check* 用 EXISTS 而不是 COUNT。
 */
class MapperSqlContractTest {

    private static final Pattern STAR = Pattern.compile("(?i)select\\s+\\*|\\b\\w+\\.\\*");

    @Test
    void noMapperSqlSelectsEveryColumn() throws IOException {
        for (String sql : allSql()) {
            assertThat(STAR.matcher(sql).find()).as(sql).isFalse();
        }
    }

    @Test
    void uniquenessChecksUseExists() throws IOException {
        var checks = new ArrayList<String>();
        try (Stream<Path> xml = Files.list(Path.of("src/main/resources/mapper"))) {
            for (Path file : xml.toList()) {
                var matcher = Pattern.compile("(?s)<select id=\"check\\w+\".*?</select>").matcher(Files.readString(file, StandardCharsets.UTF_8));
                while (matcher.find()) {
                    checks.add(matcher.group());
                }
            }
        }
        for (Class<?> mapper : List.of(SysRoleMapper.class, SysUserMapper.class, SysDeptMapper.class)) {
            for (var method : mapper.getDeclaredMethods()) {
                if (method.getName().startsWith("check") && method.isAnnotationPresent(Select.class)) {
                    checks.add(String.join(" ", method.getAnnotation(Select.class).value()));
                }
            }
        }
        assertThat(checks).hasSizeGreaterThanOrEqualTo(6).allSatisfy(sql ->
                assertThat(sql).containsIgnoringCase("EXISTS").doesNotContainIgnoringCase("COUNT("));
    }

    private static List<String> allSql() throws IOException {
        var sql = new ArrayList<String>();
        try (Stream<Path> xml = Files.list(Path.of("src/main/resources/mapper"))) {
            for (Path file : xml.toList()) {
                sql.add(Files.readString(file, StandardCharsets.UTF_8));
            }
        }
        try (Stream<Path> sources = Files.list(Path.of("src/main/java/com/alpha/system/mapper"))) {
            for (Path file : sources.toList()) {
                // import 语句里的通配符不是 SQL
                sql.add(Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                        .filter(line -> !line.startsWith("import ")).reduce("", (a, b) -> a + "\n" + b));
            }
        }
        return sql;
    }
}
