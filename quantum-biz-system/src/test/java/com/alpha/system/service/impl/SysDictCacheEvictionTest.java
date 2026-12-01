package com.alpha.system.service.impl;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.system.domain.SysDictData;
import com.alpha.system.domain.SysDictType;
import com.alpha.system.mapper.SysDictDataMapper;
import com.alpha.system.mapper.SysDictTypeMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * 字典缓存必须在事务提交后清除：提交前清掉的话，并发读会把旧值回填进缓存。
 */
class SysDictCacheEvictionTest {

    private final SysDictTypeMapper typeMapper = mock(SysDictTypeMapper.class);
    private final ConcurrentMapCacheManager caches = new ConcurrentMapCacheManager(CacheKeyConstant.SYS_DICT);
    private final Cache cache = caches.getCache(CacheKeyConstant.SYS_DICT);
    private final SysDictDataServiceImpl dataService = spy(new SysDictDataServiceImpl(typeMapper, caches));
    private final SysDictTypeServiceImpl typeService = spy(new SysDictTypeServiceImpl(mock(SysDictDataMapper.class), caches));

    @BeforeEach
    void begin() {
        TransactionSynchronizationManager.initSynchronization();
        cache.put("gender", List.of());
        cache.put("unrelated", List.of());
        when(typeMapper.selectCountByQuery(any())).thenReturn(1L);
    }

    @AfterEach
    void end() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void transactionalWritesDoNotEvictBeforeCommit() {
        for (Class<?> type : List.of(SysDictDataServiceImpl.class, SysDictTypeServiceImpl.class)) {
            Arrays.stream(type.getDeclaredMethods())
                    .filter(method -> method.isAnnotationPresent(Transactional.class))
                    .forEach(method -> assertThat(method.isAnnotationPresent(CacheEvict.class))
                            .as("%s 在提交前清缓存", method)
                            .isFalse());
        }
    }

    @Test
    void insertingDictDataEvictsItsTypeAfterCommit() {
        doReturn(true).when(dataService).save(any(SysDictData.class));

        dataService.insertDictData(data(null, "gender"));

        assertThat(cache.get("gender")).isNotNull();
        commit();
        assertThat(cache.get("gender")).isNull();
        assertThat(cache.get("unrelated")).isNotNull();
    }

    @Test
    void deletingDictDataEvictsEveryAffectedTypeAfterCommit() {
        var ids = List.of(1L, 2L);
        doReturn(List.of(data(1L, "gender"), data(2L, "gender"))).when(dataService).listByIds(ids);
        when(typeMapper.selectListByQueryAs(any(), eq(String.class))).thenReturn(List.of("gender"));
        doReturn(true).when(dataService).removeByIds(ids);

        dataService.deleteDictDataByIds(ids);

        assertThat(cache.get("gender")).isNotNull();
        commit();
        assertThat(cache.get("gender")).isNull();
        assertThat(cache.get("unrelated")).isNotNull();
    }

    @Test
    void updatingADictTypeClearsTheCacheAfterCommit() {
        var stored = type("gender");
        doReturn(stored).when(typeService).getById(5L);
        doReturn(true).when(typeService).updateById(any(SysDictType.class));

        typeService.updateDictType(type("gender"));

        assertThat(cache.get("gender")).isNotNull();
        commit();
        assertThat(cache.get("gender")).isNull();
        assertThat(cache.get("unrelated")).isNull();
    }

    private static void commit() {
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }

    private static SysDictData data(Long id, String type) {
        var data = new SysDictData();
        data.setId(id);
        data.setDictType(type);
        return data;
    }

    private static SysDictType type(String dictType) {
        var type = new SysDictType();
        type.setId(5L);
        type.setDictType(dictType);
        return type;
    }
}
