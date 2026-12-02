package com.alpha.system.security;

import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.system.domain.DeptDescendant;
import com.alpha.system.domain.RolePermission;
import com.alpha.system.domain.SysRole;
import com.alpha.system.domain.SysRoleDept;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysMenuMapper;
import com.alpha.system.mapper.SysRoleMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 非管理员不能分配或定义超出自身数据范围的角色。
 */
class RoleDelegationPolicyTest {

    private final SysRoleMapper roles = mock(SysRoleMapper.class);
    private final SysDeptMapper departments = mock(SysDeptMapper.class);
    private final RoleDelegationPolicy policy = new RoleDelegationPolicy(roles, mock(SysMenuMapper.class), departments);

    @BeforeEach
    void setUp() {
        when(roles.selectRolePermissions(any())).thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void assigningARoleWithinTheActorsDeptsIsAllowed() {
        UserContext.setUser(deptManager());
        when(roles.selectListByIds(Set.of(5L))).thenReturn(List.of(role(5L, DataScopeType.CUSTOM)));
        when(departments.selectRoleDepts(any())).thenReturn(List.of(roleDept(5L, 10L), roleDept(5L, 11L)));

        assertThatCode(() -> policy.checkAssignment(List.of(5L), 10L)).doesNotThrowAnyException();
    }

    @Test
    void assigningACustomRoleReachingOutsideTheActorsDeptsIsDenied() {
        UserContext.setUser(deptManager());
        when(roles.selectListByIds(Set.of(5L))).thenReturn(List.of(role(5L, DataScopeType.CUSTOM)));
        when(departments.selectRoleDepts(any())).thenReturn(List.of(roleDept(5L, 10L), roleDept(5L, 20L)));

        assertThatThrownBy(() -> policy.checkAssignment(List.of(5L), 10L)).isInstanceOf(BizException.class);
    }

    @Test
    void assigningADeptRoleToAUserOutsideTheActorsDeptsIsDenied() {
        UserContext.setUser(deptManager());
        when(roles.selectListByIds(Set.of(5L))).thenReturn(List.of(role(5L, DataScopeType.DEPT)));

        assertThatThrownBy(() -> policy.checkAssignment(List.of(5L), 20L)).isInstanceOf(BizException.class);
    }

    @Test
    void assigningAnAllScopeRoleIsDenied() {
        UserContext.setUser(deptManager());
        when(roles.selectListByIds(Set.of(5L))).thenReturn(List.of(role(5L, DataScopeType.ALL)));

        assertThatThrownBy(() -> policy.checkAssignment(List.of(5L), 10L)).isInstanceOf(BizException.class);
    }

    @Test
    void assigningAPermissionTheActorLacksIsDenied() {
        UserContext.setUser(deptManager());
        when(roles.selectListByIds(Set.of(5L))).thenReturn(List.of(role(5L, DataScopeType.DEPT)));
        when(roles.selectRolePermissions(any())).thenReturn(List.of(new RolePermission().setRoleId(5L).setPerms("system:user:remove")));

        assertThatThrownBy(() -> policy.checkAssignment(List.of(5L), 10L)).isInstanceOf(BizException.class);
    }

    @Test
    void assigningAChildScopeRoleReachingAnInvisibleChildDeptIsDenied() {
        UserContext.setUser(deptManager());
        when(roles.selectListByIds(Set.of(5L))).thenReturn(List.of(role(5L, DataScopeType.DEPT_AND_CHILD)));
        when(departments.selectDescendants(any())).thenReturn(List.of(descendant(10L, 10L), descendant(10L, 30L)));

        assertThatThrownBy(() -> policy.checkAssignment(List.of(5L), 10L)).isInstanceOf(BizException.class);
    }

    @Test
    void assignmentQueriesStayConstantRegardlessOfRoleCount() {
        UserContext.setUser(deptManager());
        var ids = new java.util.ArrayList<Long>();
        var stored = new java.util.ArrayList<SysRole>();
        var links = new java.util.ArrayList<SysRoleDept>();
        for (long id = 100; id < 150; id++) {
            ids.add(id);
            stored.add(role(id, id % 2 == 0 ? DataScopeType.CUSTOM : DataScopeType.DEPT_AND_CHILD));
            links.add(roleDept(id, 11L));
        }
        when(roles.selectListByIds(any())).thenReturn(stored);
        when(departments.selectRoleDepts(any())).thenReturn(links);
        when(departments.selectDescendants(any())).thenReturn(List.of(descendant(10L, 10L), descendant(10L, 11L)));

        assertThatCode(() -> policy.checkAssignment(ids, 10L)).doesNotThrowAnyException();

        verify(roles, times(1)).selectListByIds(any());
        verify(roles, times(1)).selectRolePermissions(any());
        verify(departments, times(1)).selectRoleDepts(any());
        verify(departments, times(1)).selectDescendants(any());
        verify(departments, never()).selectDeptIdsByRoleId(any());
        verify(departments, never()).selectChildDeptIds(any());
    }

    @Test
    void preparedAssignmentsCheckEachRowAgainstItsOwnRoles() {
        UserContext.setUser(deptManager());
        when(roles.selectListByIds(any())).thenReturn(List.of(role(5L, DataScopeType.CUSTOM), role(6L, DataScopeType.CUSTOM)));
        when(departments.selectRoleDepts(any())).thenReturn(List.of(roleDept(5L, 10L), roleDept(6L, 20L)));

        var prepared = policy.prepareAssignments(List.of(5L, 6L), List.of(10L));

        assertThatCode(() -> prepared.check(List.of(5L), 10L)).doesNotThrowAnyException();
        assertThatThrownBy(() -> prepared.check(List.of(6L), 10L)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> prepared.check(List.of(7L), 10L)).isInstanceOf(BizException.class);
        verify(roles, times(1)).selectListByIds(any());
    }

    @Test
    void preparedAssignmentsReportMissingAuthenticationPerCheck() {
        var prepared = policy.prepareAssignments(List.of(5L), List.of(10L));

        assertThatCode(() -> prepared.check(List.of(), 10L)).doesNotThrowAnyException();
        assertThatThrownBy(() -> prepared.check(List.of(5L), 10L)).isInstanceOf(BizException.class).hasMessageContaining("未认证");
        org.mockito.Mockito.verifyNoInteractions(roles, departments);
    }

    @Test
    void definingADeptWideRoleWithoutAllScopeIsDenied() {
        UserContext.setUser(deptManager());

        assertThatThrownBy(() -> policy.checkDefinition(role(null, DataScopeType.DEPT_AND_CHILD), null, null))
                .isInstanceOf(BizException.class);
    }

    @Test
    void definingACustomRoleOutsideTheActorsDeptsIsDenied() {
        UserContext.setUser(deptManager());

        assertThatThrownBy(() -> policy.checkDefinition(role(null, DataScopeType.CUSTOM), null, List.of(10L, 20L)))
                .isInstanceOf(BizException.class);
    }

    @Test
    void definingASelfRoleIsAllowed() {
        UserContext.setUser(deptManager());

        assertThatCode(() -> policy.checkDefinition(role(null, DataScopeType.SELF), null, null)).doesNotThrowAnyException();
    }

    @Test
    void definingOrDeletingARoleWithoutAConcreteScopeIsDenied() {
        UserContext.setUser(deptManager());

        for (var scope : List.of(DataScopeType.DEFAULT, DataScopeType.DENY_ALL)) {
            assertThatThrownBy(() -> policy.checkDefinition(role(null, scope), null, null)).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> policy.prepareDefinitions(List.of(role(5L, scope))).check(role(5L, scope)))
                    .isInstanceOf(BizException.class);
        }
    }

    @Test
    void superAdminMayDelegateAnything() {
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));

        assertThatCode(() -> policy.checkDefinition(role(null, DataScopeType.ALL), null, List.of(20L)))
                .doesNotThrowAnyException();
    }

    private static LoginUser deptManager() {
        return new LoginUser()
                .setUserId(9L)
                .setUsername("alice")
                .setDeptId(10L)
                .setDeptIds(Set.of(10L, 11L))
                .setDataScope(DataScopeType.CUSTOM.getCode());
    }

    private static SysRoleDept roleDept(Long roleId, Long deptId) {
        return new SysRoleDept().setRoleId(roleId).setDeptId(deptId);
    }

    private static DeptDescendant descendant(Long ancestorId, Long deptId) {
        return new DeptDescendant().setAncestorId(ancestorId).setDeptId(deptId);
    }

    private static SysRole role(Long id, DataScopeType scope) {
        SysRole role = new SysRole();
        role.setId(id);
        role.setRoleKey("delegated");
        role.setDataScope(scope.getCode());
        return role;
    }
}
