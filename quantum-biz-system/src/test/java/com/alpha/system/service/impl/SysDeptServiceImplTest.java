package com.alpha.system.service.impl;

import com.alpha.framework.exception.BizException;
import com.alpha.system.domain.SysDept;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysUserMapper;
import com.alpha.system.security.UserCacheRefreshEvent;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static com.alpha.system.domain.table.SysDeptTableDef.SYS_DEPT;
import static com.alpha.system.domain.table.SysUserTableDef.SYS_USER;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SysDeptServiceImplTest {

    private final SysDeptMapper deptMapper = mock(SysDeptMapper.class);
    private final SysUserMapper userMapper = mock(SysUserMapper.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final SysDeptServiceImpl service = spy(new SysDeptServiceImpl(deptMapper, userMapper, publisher));

    @Test
    void creatingADeptRefreshesUsersOfItsAncestors() {
        doReturn(dept(5L, 1L, "0,1")).when(service).getById(5L);
        doReturn(true).when(service).save(any(SysDept.class));
        var userDepts = stubUsersInDepts(List.of(7L));

        service.insertDept(dept(null, 5L, null));

        assertThat(userDepts.get()).contains("\"dept_id\" IN (0, 1, 5)");
        verify(publisher).publishEvent(new UserCacheRefreshEvent(Set.of(7L)));
    }

    @Test
    void movingADeptRefreshesUsersAlongTheOldAndNewAncestorChains() {
        doReturn(dept(1L, 3L, "0,3")).when(service).getById(1L);
        doReturn(dept(20L, 10L, "0,10")).when(service).getById(20L);
        doReturn(true).when(service).updateById(any(SysDept.class));
        var userDepts = stubUsersInDepts(List.of(7L, 8L));

        service.updateDept(dept(1L, 20L, null));

        assertThat(userDepts.get()).contains("\"dept_id\" IN (0, 3, 10, 20, 1)");
        verify(publisher).publishEvent(new UserCacheRefreshEvent(Set.of(7L, 8L)));
    }

    @Test
    void deletingADeptRefreshesUsersOfItsAncestors() {
        doReturn(dept(9L, 5L, "0,1,5")).when(service).getById(9L);
        doReturn(true).when(service).removeById(9L);
        var userDepts = stubUsersInDepts(List.of(7L));

        assertThat(service.deleteDeptById(9L)).isTrue();

        assertThat(userDepts.get()).contains("\"dept_id\" IN (0, 1, 5)");
        verify(publisher).publishEvent(new UserCacheRefreshEvent(Set.of(7L)));
    }

    @Test
    void deptTreeWithoutDataScopeContextIsEmptyInsteadOfThrowing() {
        var query = new AtomicReference<String>();
        doAnswer(call -> {
            QueryWrapper wrapper = call.getArgument(0);
            query.set(wrapper.from(SYS_DEPT).toSQL(DbType.POSTGRE_SQL));
            return List.of();
        }).when(service).list(any(QueryWrapper.class));

        assertThat(service.selectDeptTree(new SysDept())).isEmpty();
        assertThat(query.get()).contains("1 = 0");
    }

    private AtomicReference<String> stubUsersInDepts(List<Long> userIds) {
        var sql = new AtomicReference<String>();
        when(userMapper.selectListByQueryAs(any(QueryWrapper.class), eq(Long.class))).thenAnswer(call -> {
            QueryWrapper query = call.getArgument(0);
            sql.set(query.from(SYS_USER).toSQL(DbType.POSTGRE_SQL));
            return userIds;
        });
        return sql;
    }

    @Test
    void movingUnderAParentWhoseAncestorsMerelyContainTheIdDigitsIsAllowed() {
        // 部门 1 移到部门 20 下：20 的祖先串 "0,10" 含子串 "1"，但 1 并不是 20 的祖先
        doReturn(dept(1L, 0L, "0")).when(service).getById(1L);
        doReturn(dept(20L, 10L, "0,10")).when(service).getById(20L);
        doReturn(true).when(service).updateById(any(SysDept.class));

        assertThat(service.updateDept(dept(1L, 20L, null))).isTrue();

        verify(deptMapper).updateChildrenAncestors("0,1", "0,10,20,1");
    }

    @Test
    void movingUnderADescendantIsRejected() {
        doReturn(dept(1L, 0L, "0")).when(service).getById(1L);
        doReturn(dept(5L, 3L, "0,1,3")).when(service).getById(5L);

        assertThatThrownBy(() -> service.updateDept(dept(1L, 5L, null)))
                .isInstanceOf(BizException.class)
                .hasMessage("不能设置子部门为父部门");
    }

    private static SysDept dept(Long id, Long parentId, String ancestors) {
        var dept = new SysDept();
        dept.setId(id);
        dept.setParentId(parentId);
        dept.setAncestors(ancestors);
        dept.setDeptName("dept-" + id);
        return dept;
    }

    @Test
    void normalizeUpdateParentIdShouldMapTopLevelSelfReferenceToRoot() {
        assertThat(SysDeptServiceImpl.normalizeUpdateParentId(100L, 100L, 0L, "0"))
                .isEqualTo(0L);
        assertThat(SysDeptServiceImpl.normalizeUpdateParentId(100L, 100L, 100L, "0"))
                .isEqualTo(0L);
    }

    @Test
    void normalizeUpdateParentIdShouldKeepNonRootSelfReferenceForValidation() {
        assertThat(SysDeptServiceImpl.normalizeUpdateParentId(100L, 100L, 99L, "0,99"))
                .isEqualTo(100L);
    }

    @Test
    void normalizeUpdateParentIdShouldMapBlankParentToRoot() {
        assertThat(SysDeptServiceImpl.normalizeUpdateParentId(100L, null, 0L, "0"))
                .isEqualTo(0L);
    }

    @Test
    void shouldRejectSelfParentShouldAllowRootDeptKeepingRootParent() {
        assertThat(SysDeptServiceImpl.shouldRejectSelfParent(0L, 0L, 0L, "0"))
                .isFalse();
    }

    @Test
    void shouldRejectSelfParentShouldRejectNonTopLevelDept() {
        assertThat(SysDeptServiceImpl.shouldRejectSelfParent(100L, 100L, 99L, "0,99"))
                .isTrue();
    }
}
