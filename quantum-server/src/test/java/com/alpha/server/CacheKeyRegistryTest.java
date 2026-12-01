package com.alpha.server;

import com.alpha.cache.constant.CacheKeyConstant;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CacheKeyConstant 是唯一的缓存 key 注册表：格式 quantum:{模块}:{实体}[:{id}]，前缀唯一、无双冒号，
 * 业务源码不再自带 key 字面量。
 */
class CacheKeyRegistryTest {

    /** Spring Cache 的缓存名（展示在监控页），Redis 中的实际前缀由 springCachePrefix 拼出。 */
    private static final Set<String> SPRING_CACHE_NAMES = Set.of(CacheKeyConstant.SYS_DICT);

    private static final List<String> LEGACY_KEY_LITERALS = List.of(
            "\"auth:", "\"rate:", "\"repeat:", "\"online:", "\"lock:", "\"cache:", "\"sys:dict", "\"quantum:");

    @Test
    void everyRedisKeyPrefixIsNamespacedAndUnique() {
        List<String> keys = registeredKeys();
        assertThat(keys).hasSizeGreaterThan(10).doesNotHaveDuplicates();
        assertThat(keys).allSatisfy(key -> {
            assertThat(key).startsWith("quantum:");
            assertThat(key).doesNotContain("::");
        });
        for (String a : keys) {
            for (String b : keys) {
                if (!a.equals(b)) {
                    assertThat(b).as("%s 是 %s 的前缀，key 会串用", a, b).doesNotStartWith(a);
                }
            }
        }
    }

    @Test
    void springCacheKeysHaveNoDoubleColon() {
        assertThat(CacheKeyConstant.springCachePrefix(CacheKeyConstant.SYS_DICT)).isEqualTo("quantum:cache:sys:dict:");
    }

    @Test
    void cacheLockKeyKeepsASingleNamespace() {
        String lockKey = CacheKeyConstant.cacheLockKey(CacheKeyConstant.springCachePrefix(CacheKeyConstant.SYS_DICT) + "k");
        assertThat(lockKey).isEqualTo("quantum:lock:cache:sys:dict:k");
        assertThat(lockKey.split("quantum:", -1)).hasSize(2);
    }

    @Test
    void sourcesBuildKeysOnlyFromTheRegistry() {
        Map<String, List<String>> hits = LEGACY_KEY_LITERALS.stream().collect(Collectors.toMap(Function.identity(), literal ->
                SourceScan.linesContaining(literal).stream()
                        .filter(hit -> !hit.contains("CacheKeyConstant.java"))
                        .toList()));
        assertThat(hits).allSatisfy((literal, files) -> assertThat(files).as(literal).isEmpty());
    }

    @Test
    void legacyKeyHoldersAreGone() {
        assertThat(SourceScan.linesContaining("REDIS_TOKEN_PREFIX")).isEmpty();
        assertThat(SourceScan.linesContaining("CommonConstants.USER_TOKEN_PREFIX")).isEmpty();
        assertThat(SourceScan.linesContaining("REDIS_KEY_PREFIX")).isEmpty();
        assertThat(SourceScan.linesContaining("CacheConstants.SYNC_TOPIC")).isEmpty();
    }

    private static List<String> registeredKeys() {
        List<String> keys = new ArrayList<>();
        for (Field field : CacheKeyConstant.class.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) || field.getType() != String.class) {
                continue;
            }
            String value = (String) readStatic(field);
            keys.add(SPRING_CACHE_NAMES.contains(value) ? CacheKeyConstant.springCachePrefix(value) : value);
        }
        return keys;
    }

    private static Object readStatic(Field field) {
        try {
            return field.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
