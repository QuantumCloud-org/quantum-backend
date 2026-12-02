package com.alpha.server;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * hutool 只保留单模块：验证码 hutool-captcha、User-Agent 解析 hutool-http。
 * 通用工具（字符串、集合、ID、摘要、IO、数字、日期、Bean 拷贝、HTML 清洗）已回归 JDK / Spring，不得再引入。
 */
class HutoolUsageGuardTest {

    private static final Path ROOT = Path.of("..");

    private static final Pattern REPLACED_IMPORT = Pattern.compile(
            "^import\\s+(?:static\\s+)?cn\\.hutool\\.[\\w.]*\\b(StrUtil|CollUtil|IdUtil|DigestUtil|FileUtil|IoUtil|NumberUtil"
                    + "|DateUtil|ListUtil|BeanUtil|CopyOptions|HtmlUtil|DesensitizedUtil)\\b");

    private static final Pattern HUTOOL_IMPORT = Pattern.compile("^import\\s+(?:static\\s+)?(cn\\.hutool\\.[\\w.]+)");

    /** 非 import 行里对 hutool-core 的全限定引用（绕过 import 守卫的写法） */
    private static final Pattern QUALIFIED_CORE_USAGE = Pattern.compile("^(?!\\s*import\\s).*?\\b(cn\\.hutool\\.core\\.[\\w.]+)");

    private static final List<String> ALLOWED_PACKAGES = List.of("cn.hutool.captcha.", "cn.hutool.http.useragent.");

    private static final Pattern HUTOOL_ARTIFACT = Pattern.compile(
            "<groupId>\\s*cn\\.hutool\\s*</groupId>\\s*<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");

    @Test
    void replacedHutoolUtilitiesAreNotImported() {
        assertThat(importLines(REPLACED_IMPORT)).isEmpty();
    }

    @Test
    void hutoolImportsStayInsideTheKeptModules() {
        List<String> violations = new ArrayList<>();
        for (String hit : importLines(HUTOOL_IMPORT)) {
            if (ALLOWED_PACKAGES.stream().noneMatch(hit::contains)) {
                violations.add(hit);
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    void hutoolCoreIsNotReferencedByFullyQualifiedName() {
        assertThat(importLines(QUALIFIED_CORE_USAGE)).isEmpty();
    }

    @Test
    void pomsReferenceOnlyTheKeptHutoolModules() {
        Set<String> artifacts = new TreeSet<>();
        for (Path pom : files(ROOT, "pom.xml")) {
            Matcher matcher = HUTOOL_ARTIFACT.matcher(read(pom));
            while (matcher.find()) {
                artifacts.add(matcher.group(1));
            }
        }
        assertThat(artifacts).containsExactlyInAnyOrder("hutool-captcha", "hutool-http");
    }

    /** 扫描 main 与 test 源码，返回 "相对路径:行号 命中内容" 列表。 */
    private static List<String> importLines(Pattern pattern) {
        List<String> hits = new ArrayList<>();
        for (Path file : files(ROOT, ".java")) {
            String path = file.toString();
            if (!path.contains("/src/main/java/") && !path.contains("/src/test/java/")) {
                continue;
            }
            List<String> lines = SourceScan.read(file);
            for (int i = 0; i < lines.size(); i++) {
                Matcher matcher = pattern.matcher(lines.get(i));
                if (matcher.find()) {
                    hits.add(ROOT.relativize(file) + ":" + (i + 1) + " " + matcher.group(1));
                }
            }
        }
        return hits;
    }

    private static List<Path> files(Path root, String suffix) {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(p -> p.toString().endsWith(suffix))
                    .filter(p -> !p.toString().contains("/target/"))
                    .filter(p -> !p.toString().contains("/node_modules/"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
