package com.alpha.system.security;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.cache.util.CacheClient;
import com.alpha.framework.entity.LoginUser;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.security.token.SessionGeneration;
import com.alpha.security.token.TokenProperties;
import com.alpha.security.token.TokenService;
import com.alpha.system.domain.DeptDescendant;
import com.alpha.system.domain.RolePermission;
import com.alpha.system.domain.SysDept;
import com.alpha.system.domain.SysRole;
import com.alpha.system.domain.SysUser;
import com.alpha.system.domain.SysUserRole;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysMenuMapper;
import com.alpha.system.mapper.SysRoleMapper;
import com.alpha.system.mapper.SysUserMapper;
import com.alpha.system.service.impl.UserDetailsServiceImpl;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 角色/菜单变更后的会话刷新：身份与权限批量加载，SQL 次数与受影响用户数无关。
 */
class UserSessionInvalidationServiceTest {

    private static final int USERS = 30;

    private final CacheClient cache = mock(CacheClient.class);
    private final SysUserMapper users = mock(SysUserMapper.class);
    private final SysRoleMapper roles = mock(SysRoleMapper.class);
    private final SysMenuMapper menus = mock(SysMenuMapper.class);
    private final SysDeptMapper departments = mock(SysDeptMapper.class);
    private final UserDetailsServiceImpl details = new UserDetailsServiceImpl(users, roles, menus, departments);
    private final SessionGeneration generations = mock(SessionGeneration.class);
    private final UserSessionInvalidationService invalidation =
            new UserSessionInvalidationService(new TokenService(cache, properties(), details, generations));

    @Test
    void refreshingManyUsersLoadsIdentitiesInConstantQueries() {
        var ids = stubSessions();
        var stored = new ArrayList<SysUser>();
        var links = new ArrayList<SysUserRole>();
        for (Long id : ids) {
            var user = new SysUser();
            user.setId(id);
            user.setUsername("u" + id);
            user.setStatus(1);
            user.setDeptId(10L);
            stored.add(user);
            links.add(new SysUserRole().setUserId(id).setRoleId(id % 2 == 0 ? 2L : 3L));
        }
        when(users.selectListByQuery(any())).thenReturn(stored);
        when(roles.selectActiveUserRoles(anyCollection())).thenReturn(links);
        when(roles.selectListByIds(any())).thenReturn(List.of(role(2L, DataScopeType.DEPT_AND_CHILD), role(3L, DataScopeType.CUSTOM)));
        when(roles.selectActiveRolePermissions(anyCollection())).thenReturn(List.of(
                new RolePermission().setRoleId(2L).setPerms("system:user:list"),
                new RolePermission().setRoleId(3L).setPerms("system:role:list")));
        var dept = new SysDept();
        dept.setId(10L);
        dept.setDeptName("研发");
        when(departments.selectListByQuery(any())).thenReturn(List.of(dept));
        when(departments.selectDescendants(anyCollection())).thenReturn(List.of(
                new DeptDescendant().setAncestorId(10L).setDeptId(10L), new DeptDescendant().setAncestorId(10L).setDeptId(11L)));
        when(departments.selectRoleDepts(anyCollection())).thenReturn(List.of(
                new com.alpha.system.domain.SysRoleDept().setRoleId(3L).setDeptId(20L)));

        invalidation.onCacheRefresh(new com.alpha.system.security.UserCacheRefreshEvent(Set.copyOf(ids)));

        verify(users, times(1)).selectListByQuery(any());
        verify(roles, times(1)).selectActiveUserRoles(anyCollection());
        verify(roles, times(1)).selectListByIds(any());
        verify(roles, times(1)).selectActiveRolePermissions(anyCollection());
        verify(departments, times(1)).selectListByQuery(any());
        verify(departments, times(1)).selectDescendants(anyCollection());
        verify(departments, times(1)).selectRoleDepts(anyCollection());
        verify(users, never()).selectByUsername(anyString());
        verify(roles, never()).selectRolesByUserId(any());
        verify(menus, never()).selectPermsByUserId(any());
        var refreshed = ArgumentCaptor.forClass(LoginUser.class);
        verify(cache, times(USERS)).replaceIfPresent(anyString(), refreshed.capture(), any(Duration.class));
        assertThat(refreshed.getAllValues()).filteredOn(user -> user.getUserId() == 2L).singleElement().satisfies(user -> {
            assertThat(user.getPermissions()).containsExactly("system:user:list");
            assertThat(user.getDeptIds()).containsExactlyInAnyOrder(10L, 11L);
            assertThat(user.getDeptName()).isEqualTo("研发");
            assertThat(user.getTokenId()).isEqualTo("t2");
        });
        assertThat(refreshed.getAllValues()).filteredOn(user -> user.getUserId() == 3L).singleElement()
                .satisfies(user -> assertThat(user.getDeptIds()).containsExactly(20L));
    }

    @Test
    void disabledOrMissingUsersKeepTheirSingleUserOutcome() {
        var ids = stubSessions();
        var disabled = new SysUser();
        disabled.setId(ids.getFirst());
        disabled.setUsername("u" + ids.getFirst());
        disabled.setStatus(0);
        when(users.selectListByQuery(any())).thenReturn(List.of(disabled));

        invalidation.onCacheRefresh(new com.alpha.system.security.UserCacheRefreshEvent(Set.copyOf(ids)));

        // 禁用者踢下线；查无此人的只告警、不动会话
        verify(generations).revoke(ids.getFirst());
        verify(generations, never()).revoke(ids.get(1));
        verify(cache, never()).replaceIfPresent(anyString(), any(), any(Duration.class));
    }

    private List<Long> stubSessions() {
        var ids = new ArrayList<Long>();
        for (long id = 2; id < 2 + USERS; id++) {
            long userId = id;
            ids.add(userId);
            when(cache.<String>zRangeByScore(eq(CacheKeyConstant.AUTH_USER_TOKENS + userId), anyDouble(), eq(Double.POSITIVE_INFINITY)))
                    .thenReturn(List.of("t" + userId));
        }
        when(cache.<LoginUser>getAll(anyCollection())).thenAnswer(call -> {
            Collection<String> keys = call.getArgument(0);
            String key = keys.iterator().next();
            String token = key.substring(CacheKeyConstant.AUTH_ACCESS_TOKEN.length());
            long userId = Long.parseLong(token.substring(1));
            return Map.of(key, new LoginUser().setUserId(userId).setUsername("u" + userId).setTokenId(token));
        });
        when(cache.getExpire(anyString())).thenReturn(600L);
        return ids;
    }

    private static SysRole role(Long id, DataScopeType scope) {
        var role = new SysRole();
        role.setId(id);
        role.setRoleKey("r" + id);
        role.setDataScope(scope.getCode());
        return role;
    }

    private static TokenProperties properties() {
        var properties = new TokenProperties();
        properties.setSecret("synthetic".repeat(8));
        return properties;
    }
}
