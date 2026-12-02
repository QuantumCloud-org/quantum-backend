package com.alpha.system.service.impl;

import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.system.domain.SysRole;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysMenuMapper;
import com.alpha.system.mapper.SysRoleDeptMapper;
import com.alpha.system.mapper.SysRoleMapper;
import com.alpha.system.mapper.SysRoleMenuMapper;
import com.alpha.system.mapper.SysUserRoleMapper;
import com.alpha.system.security.RoleDelegationPolicy;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 批量删除角色：查询次数与角色数无关，校验顺序与错误消息不变。
 */
class SysRoleServiceImplDeleteTest {

    private final SysRoleMapper roles = mock(SysRoleMapper.class);
    private final SysRoleMenuMapper roleMenus = mock(SysRoleMenuMapper.class);
    private final SysRoleDeptMapper roleDepts = mock(SysRoleDeptMapper.class);
    private final SysUserRoleMapper userRoles = mock(SysUserRoleMapper.class);
    private final SysDeptMapper departments = mock(SysDeptMapper.class);
    private final SysRoleServiceImpl service = spy(new SysRoleServiceImpl(roles, roleMenus, roleDepts, userRoles,
            mock(ApplicationEventPublisher.class), new RoleDelegationPolicy(roles, mock(SysMenuMapper.class), departments)));

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void deletingManyRolesUsesAConstantNumberOfStatements() {
        UserContext.setUser(new LoginUser().setUserId(9L).setUsername("manager").setDeptIds(Set.of(10L))
                .setDataScope(DataScopeType.CUSTOM.getCode()));
        var ids = new ArrayList<Long>();
        var stored = new ArrayList<SysRole>();
        for (long id = 100; id < 160; id++) {
            ids.add(id);
            stored.add(role(id, "r" + id));
        }
        doReturn(stored).when(service).list(any(QueryWrapper.class));
        doReturn(true).when(service).removeByIds(ids);
        when(userRoles.selectAssignedRoleIds(ids)).thenReturn(Set.of());

        service.deleteRoleByIds(ids);

        verify(service, times(1)).list(any(QueryWrapper.class));
        verify(userRoles, times(1)).selectAssignedRoleIds(ids);
        verify(roles, times(1)).selectRolePermissions(any());
        verify(departments, times(1)).selectRoleDepts(any());
        verify(roleMenus, times(1)).deleteByRoleIds(ids);
        verify(roleDepts, times(1)).deleteByRoleIds(ids);
        verify(roles, never()).countUserByRoleId(any());
        verify(service, never()).getById(any());
        verify(roleMenus, never()).deleteByRoleId(any());
    }

    @Test
    void firstOffendingRoleInRequestOrderDecidesTheMessage() {
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));
        var ids = List.of(5L, 1L, 6L);
                when(userRoles.selectAssignedRoleIds(ids)).thenReturn(Set.of(6L));

        assertThatThrownBy(() -> service.deleteRoleByIds(ids)).isInstanceOf(BizException.class)
                .hasMessage("不允许操作超级管理员角色");
        var rest = List.of(5L, 6L);
        doReturn(List.of(role(5L, "审计"), role(6L, "运维"))).when(service).list(any(QueryWrapper.class));
        when(userRoles.selectAssignedRoleIds(rest)).thenReturn(Set.of(6L));
        assertThatThrownBy(() -> service.deleteRoleByIds(rest)).isInstanceOf(BizException.class)
                .hasMessage("角色 运维 已分配给用户，不能删除");
        verify(roleMenus, never()).deleteByRoleIds(any());
    }

    @Test
    void outOfScopeRoleIsStillDenied() {
        UserContext.setUser(new LoginUser().setUserId(9L).setUsername("manager").setDeptIds(Set.of(10L))
                .setDataScope(DataScopeType.CUSTOM.getCode()));
        var ids = List.of(5L);
        var role = role(5L, "跨部门");
        role.setDataScope(DataScopeType.DEPT_AND_CHILD.getCode());
        doReturn(List.of(role)).when(service).list(any(QueryWrapper.class));
        when(userRoles.selectAssignedRoleIds(ids)).thenReturn(Set.of());

        assertThatThrownBy(() -> service.deleteRoleByIds(ids)).isInstanceOf(BizException.class)
                .hasMessage("无权委派该角色、权限或部门");
    }

    private static SysRole role(Long id, String name) {
        var role = new SysRole();
        role.setId(id);
        role.setRoleName(name);
        role.setRoleKey("k" + id);
        role.setDataScope(DataScopeType.CUSTOM.getCode());
        return role;
    }
}
