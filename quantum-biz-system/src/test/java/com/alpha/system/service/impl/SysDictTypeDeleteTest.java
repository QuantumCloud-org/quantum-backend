package com.alpha.system.service.impl;

import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.system.domain.SysDictType;
import com.alpha.system.mapper.SysDictDataMapper;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 批量删除字典类型：取数与删数据各一次，管理员字典仍按顺序拒绝。
 */
class SysDictTypeDeleteTest {

    private final SysDictDataMapper data = mock(SysDictDataMapper.class);
    private final SysDictTypeServiceImpl service = spy(new SysDictTypeServiceImpl(data, new ConcurrentMapCacheManager()));

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        org.springframework.transaction.support.TransactionSynchronizationManager.clear();
        UserContext.clear();
    }

    @Test
    void deletingManyTypesUsesOneLookupAndOneDataDelete() {
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));
        var ids = new ArrayList<Long>();
        var stored = new ArrayList<SysDictType>();
        for (long id = 1; id <= 40; id++) {
            ids.add(id);
            stored.add(type(id, "type_" + id, "biz"));
        }
        doReturn(stored).when(service).listByIds(ids);
        doReturn(true).when(service).removeByIds(ids);

        service.deleteDictTypeByIds(ids);

        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(data, times(1)).deleteByQuery(query.capture());
        verify(service, never()).getById(any());
        String sql = query.getValue().from("sys_dict_data").toSQL(DbType.POSTGRE_SQL);
        assertThat(sql).contains("IN").contains("type_1").contains("type_40");
    }

    @Test
    void adminDictionaryIsRejectedForNonAdmins() {
        UserContext.setUser(new LoginUser().setUserId(9L).setUsername("manager"));
        var ids = List.of(1L, 2L);
        doReturn(List.of(type(1L, "a", "biz"), type(2L, "b", "admin"))).when(service).listByIds(ids);

        assertThatThrownBy(() -> service.deleteDictTypeByIds(ids)).isInstanceOf(BizException.class)
                .hasMessage("无权操作管理员字典");
        verify(service, never()).removeByIds(any());
    }

    private static SysDictType type(Long id, String key, String business) {
        var type = new SysDictType();
        type.setId(id);
        type.setDictType(key);
        type.setBusiness(business);
        return type;
    }
}
