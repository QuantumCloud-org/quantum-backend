package com.alpha.server;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 模块依赖图契约（不引入 ArchUnit 的轻量源码扫描）：
 * 源码直接 import 的 com.alpha 兄弟模块必须在本模块 pom 显式声明，不靠传递；
 * cache 不依赖 framework；Controller 不直接依赖 Mapper。
 * <p>
 * 包前缀→模块表由各模块 src/main/java/com/alpha/&lt;x&gt; 目录推导，模块的 artifactId 取自其 pom。
 */
class ModuleDependencyContractTest {

    private static final Path ROOT = Path.of("..");

    private static final Pattern ALPHA_IMPORT = Pattern.compile("^import\\s+(?:static\\s+)?com\\.alpha\\.(\\w+)\\.", Pattern.MULTILINE);

    private static final Pattern DEPENDENCY = Pattern.compile("<dependency>(.*?)</dependency>", Pattern.DOTALL);

    private static final Pattern GROUP_ID = Pattern.compile("<groupId>\\s*([^<\\s]+)\\s*</groupId>");

    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");

    private static final Pattern MAPPER_REFERENCE = Pattern.compile("com\\.alpha\\.[\\w.]*\\.\\w*Mapper\\b");

    /** 有 src/main/java 的模块：包前缀 → 模块。 */
    private static Map<String, Module> modulesByPackage() {
        Map<String, Module> modules = new TreeMap<>();
        for (Path pom : modulePoms()) {
            Path dir = pom.getParent();
            Path base = dir.resolve("src/main/java/com/alpha");
            if (!Files.isDirectory(base)) {
                continue;
            }
            String pomXml = readString(pom);
            String artifactId = ownArtifactId(pomXml);
            for (Path pkg : list(base)) {
                if (Files.isDirectory(pkg)) {
                    Module previous = modules.put(pkg.getFileName().toString(), new Module(dir, artifactId, declaredAlphaArtifacts(pomXml)));
                    assertThat(previous).as("包前缀 com.alpha.%s 只能属于一个模块", pkg.getFileName()).isNull();
                }
            }
        }
        return modules;
    }

    @Test
    void packagePrefixTableCoversEveryModule() {
        assertThat(modulesByPackage()).containsOnlyKeys(
                "cache", "file", "framework", "logging", "orm", "security", "system", "mcp", "server");
    }

    @Test
    void directlyImportedSiblingModulesAreDeclared() {
        Map<String, Module> modules = modulesByPackage();
        List<String> violations = new ArrayList<>();
        for (Map.Entry<String, Module> entry : modules.entrySet()) {
            Module module = entry.getValue();
            for (String pkg : importedAlphaPackages(module.dir())) {
                Module target = modules.get(pkg);
                assertThat(target).as("%s import 了未知包前缀 com.alpha.%s", module.artifactId(), pkg).isNotNull();
                if (target != module && !module.declared().contains(target.artifactId())) {
                    violations.add(module.artifactId() + " imports com.alpha." + pkg + " but does not declare " + target.artifactId());
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    void cacheDoesNotDependOnFramework() {
        Module cache = modulesByPackage().get("cache");
        assertThat(cache.declared()).doesNotContain("quantum-common-framework");
        assertThat(importedAlphaPackages(cache.dir())).containsOnly("cache");
    }

    @Test
    void controllersDoNotDependOnMappers() {
        List<String> violations = new ArrayList<>();
        for (Path file : SourceScan.mainSources()) {
            if (!file.getFileName().toString().endsWith("Controller.java")) {
                continue;
            }
            List<String> lines = SourceScan.read(file);
            for (int i = 0; i < lines.size(); i++) {
                if (MAPPER_REFERENCE.matcher(lines.get(i)).find()) {
                    violations.add(ROOT.relativize(file) + ":" + (i + 1));
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    private static Set<String> importedAlphaPackages(Path moduleDir) {
        Set<String> packages = new TreeSet<>();
        try (Stream<Path> walk = Files.walk(moduleDir.resolve("src/main/java"))) {
            walk.filter(p -> p.toString().endsWith(".java")).forEach(file -> {
                Matcher matcher = ALPHA_IMPORT.matcher(readString(file));
                while (matcher.find()) {
                    packages.add(matcher.group(1));
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return packages;
    }

    private static List<Path> modulePoms() {
        try (Stream<Path> walk = Files.walk(ROOT, 3)) {
            return walk.filter(p -> p.getFileName().toString().equals("pom.xml"))
                    .filter(p -> !p.toString().contains("/target/"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 模块自身 artifactId：去掉 parent 与 dependencies 段后的第一个 artifactId。 */
    private static String ownArtifactId(String pomXml) {
        String own = pomXml.replaceAll("(?s)<parent>.*?</parent>", "")
                .replaceAll("(?s)<dependencies>.*?</dependencies>", "")
                .replaceAll("(?s)<build>.*?</build>", "");
        Matcher matcher = ARTIFACT_ID.matcher(own);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static Set<String> declaredAlphaArtifacts(String pomXml) {
        Set<String> declared = new TreeSet<>();
        Matcher dependency = DEPENDENCY.matcher(pomXml);
        while (dependency.find()) {
            Matcher group = GROUP_ID.matcher(dependency.group(1));
            Matcher artifact = ARTIFACT_ID.matcher(dependency.group(1));
            if (group.find() && group.group(1).startsWith("com.alpha") && artifact.find()) {
                declared.add(artifact.group(1));
            }
        }
        return declared;
    }

    private static List<Path> list(Path dir) {
        try (Stream<Path> children = Files.list(dir)) {
            return children.sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String readString(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private record Module(Path dir, String artifactId, Set<String> declared) {
    }
}
