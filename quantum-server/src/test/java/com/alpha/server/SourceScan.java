package com.alpha.server;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** 读取各模块 src/main/java 源码，供源码级契约测试做文本断言。 */
final class SourceScan {

    private static final Path ROOT = Path.of("..");

    private SourceScan() {
    }

    /** 返回包含 needle 的 "相对路径:行号" 列表。 */
    static List<String> linesContaining(String needle) {
        List<String> hits = new ArrayList<>();
        for (Path file : mainSources()) {
            List<String> lines = read(file);
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).contains(needle)) {
                    hits.add(ROOT.relativize(file) + ":" + (i + 1));
                }
            }
        }
        return hits;
    }

    static List<Path> mainSources() {
        try (Stream<Path> walk = Files.walk(ROOT)) {
            return walk.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> p.toString().contains("/src/main/java/"))
                    .filter(p -> !p.toString().contains("/target/"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<String> read(Path file) {
        try {
            return Files.readAllLines(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
