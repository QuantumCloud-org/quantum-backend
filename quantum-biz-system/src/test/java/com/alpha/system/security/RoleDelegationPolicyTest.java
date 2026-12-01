package com.alpha.system.security;

import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.system.domain.SysRole;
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
        when(roles.selectDelegatedPermissions(any())).thenReturn(Set.of());
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void assigningARoleWithinTheActorsDeptsIsAllowed() {
        UserContext.setUser(deptManager());
        when(roles.selectListByIds(Set.of(5L))).thenReturn(List.of(role(5L, DataScopeType.CUSTOM)));
        when(departments.selectDeptIdsByRoleId(5L)).thenReturn(Set.of(10L, 11L));

        assertThatCode(() -> policy.checkAssignment(List.of(5L), 10L)).doesNotThrowAnyException();
    }

    @Test
    void assigningACustomRoleReachingOutsideTheActorsDeptsIsDenied() {
        UserContext.setUser(deptManager());
        when(roles.selectListByIds(Set.of(5L))).thenReturn(List.of(role(5L, DataScopeType.CUSTOM)));
        when(departments.selectDeptIdsByRoleId(5L)).thenReturn(Set.of(10L, 20L));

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

    private static SysRole role(Long id, DataScopeType scope) {
        SysRole role = new SysRole();
        role.setId(id);
        role.setRoleKey("delegated");
        role.setDataScope(scope.getCode());
        return role;
    }
}
