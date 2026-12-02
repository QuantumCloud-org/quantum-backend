package com.alpha.server;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JDK 25 写法守卫：扫描各模块 main 源码，禁止回退到旧写法。
 */
class ModernJavaGuardTest {

    private static final Path ROOT = Path.of("..");

    /** 唯一允许出现 java.util.Date 的位置：nimbus JWT API 只收发 Date，须在该行注明 */
    private static final String NIMBUS_BOUNDARY = "// nimbus boundary";

    private static final Pattern LEGACY_DATE = Pattern.compile("\\bjava\\.util\\.Date\\b|\\bnew Date\\(|\\bDate\\.from\\(|\\bDate\\s+\\w+");

    private static final Pattern IGNORED_CATCH = Pattern.compile("catch\\s*\\([^)]*\\bignored\\s*\\)");

    @Test
    void streamsCollectWithToListInsteadOfCollectors() {
        assertThat(hits(line -> line.contains("Collectors.toList()"))).isEmpty();
    }

    @Test
    void javaUtilDateOnlyCrossesTheNimbusBoundary() {
        assertThat(hits(line -> LEGACY_DATE.matcher(line).find() && !line.contains(NIMBUS_BOUNDARY))).isEmpty();
    }

    @Test
    void nimbusBoundaryMarkerIsOnlyUsedByTokenService() {
        assertThat(hits(line -> line.contains(NIMBUS_BOUNDARY)))
                .isNotEmpty()
                .allSatisfy(hit -> assertThat(hit).contains("TokenService.java"));
    }

    @Test
    void unusedCatchParametersUseTheUnnamedVariable() {
        assertThat(hits(line -> IGNORED_CATCH.matcher(line).find())).isEmpty();
    }

    @Test
    void logAspectKeepsTimingInLocalsInsteadOfThreadLocal() {
        Path logAspect = SourceScan.mainSources().stream()
                .filter(path -> path.endsWith("LogAspect.java"))
                .findFirst()
                .orElseThrow();

        assertThat(SourceScan.read(logAspect)).noneMatch(line -> line.contains("ThreadLocal"));
    }

    /** 返回命中条件的 "相对路径:行号 内容" 列表。 */
    private static List<String> hits(Predicate<String> condition) {
        List<String> hits = new ArrayList<>();
        for (Path file : SourceScan.mainSources()) {
            List<String> lines = SourceScan.read(file);
            for (int i = 0; i < lines.size(); i++) {
                if (condition.test(lines.get(i))) {
                    hits.add(ROOT.relativize(file) + ":" + (i + 1) + " " + lines.get(i).trim());
                }
            }
        }
        return hits;
    }
}
