package com.alpha.system.service.impl;

import com.alpha.framework.entity.LoginUser;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.security.token.LoginUserBatchLoader;
import com.alpha.system.domain.DeptDescendant;
import com.alpha.system.domain.RolePermission;
import com.alpha.system.domain.SysDept;
import com.alpha.system.domain.SysRole;
import com.alpha.system.domain.SysRoleDept;
import com.alpha.system.domain.SysUser;
import com.alpha.system.domain.SysUserRole;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysMenuMapper;
import com.alpha.system.mapper.SysRoleMapper;
import com.alpha.system.mapper.SysUserMapper;
import com.mybatisflex.core.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsPasswordService;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.alpha.system.domain.table.SysDeptTableDef.SYS_DEPT;
import static com.alpha.system.domain.table.SysUserTableDef.SYS_USER;

/**
 * 用户认证服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserDetailsServiceImpl implements UserDetailsService, UserDetailsPasswordService, LoginUserBatchLoader {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysMenuMapper menuMapper;
    private final SysDeptMapper deptMapper;

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        SysUser user = userMapper.selectByUsername(username);
        if (user == null) {
            log.warn("用户不存在: {}", username);
            throw new UsernameNotFoundException("用户不存在: " + username);
        }

        return buildLoginUser(user);
    }

    @Override
    public UserDetails updatePassword(UserDetails user, String newPassword) {
        var login = (LoginUser) user;
        if (userMapper.upgradePassword(login.getUserId(), login.getPassword(), newPassword) != 1) {
            throw new BadCredentialsException("Bad credentials");
        }
        return login.setPassword(newPassword);
    }

    /** Loads the current identity and permissions for an existing session. */
    public LoginUser loadUserById(Long userId) {
        SysUser user = userMapper.selectOneById(userId);
        if (user == null) {
            throw new UsernameNotFoundException("用户不存在");
        }
        return buildLoginUser(user);
    }

    /**
     * 批量版 loadUserByUsername：查询次数与用户数无关，供角色/菜单变更后的会话刷新使用。
     */
    @Override
    public Map<String, LoginUser> loadLoginUsers(Collection<String> usernames) {
        if (usernames.isEmpty()) {
            return Map.of();
        }
        List<SysUser> users = userMapper.selectListByQuery(QueryWrapper.create().where(SYS_USER.USERNAME.in(usernames)));
        if (users.isEmpty()) {
            return Map.of();
        }
        var userIds = users.stream().map(SysUser::getId).toList();
        Map<Long, List<Long>> roleIdsByUser = roleMapper.selectActiveUserRoles(userIds).stream()
                .collect(Collectors.groupingBy(SysUserRole::getUserId, Collectors.mapping(SysUserRole::getRoleId, Collectors.toUnmodifiableList())));
        var roleIds = roleIdsByUser.values().stream().flatMap(List::stream).collect(Collectors.toSet());
        Map<Long, SysRole> roles = roleIds.isEmpty() ? Map.of() : roleMapper.selectListByIds(roleIds).stream()
                .collect(Collectors.toMap(SysRole::getId, Function.identity()));
        var context = new BatchContext(roleIdsByUser, roles, permissionsByRole(roleIds), users, roles.values());
        Map<String, LoginUser> loaded = new HashMap<>();
        users.forEach(user -> loaded.put(user.getUsername(), context.build(user)));
        return loaded;
    }

    private Map<Long, Set<String>> permissionsByRole(Set<Long> roleIds) {
        if (roleIds.isEmpty()) {
            return Map.of();
        }
        return roleMapper.selectActiveRolePermissions(roleIds).stream()
                .collect(Collectors.groupingBy(RolePermission::getRoleId, Collectors.mapping(RolePermission::getPerms, Collectors.toSet())));
    }

    /** 批量加载的预取结果；部门名、子部门、自定义部门各一次查询。 */
    private final class BatchContext {
        private final Map<Long, List<Long>> roleIdsByUser;
        private final Map<Long, SysRole> roles;
        private final Map<Long, Set<String>> permissionsByRole;
        private final Map<Long, String> deptNames;
        private final Map<Long, Set<Long>> subtrees;
        private final Map<Long, Set<Long>> customDepts;

        private BatchContext(Map<Long, List<Long>> roleIdsByUser, Map<Long, SysRole> roles,
                             Map<Long, Set<String>> permissionsByRole, List<SysUser> users, Collection<SysRole> loadedRoles) {
            this.roleIdsByUser = roleIdsByUser;
            this.roles = roles;
            this.permissionsByRole = permissionsByRole;
            var deptIds = users.stream().map(SysUser::getDeptId).filter(Objects::nonNull).collect(Collectors.toSet());
            this.deptNames = deptIds.isEmpty() ? Map.of() : deptMapper.selectListByQuery(QueryWrapper.create()
                            .select(SYS_DEPT.ID, SYS_DEPT.DEPT_NAME).where(SYS_DEPT.ID.in(deptIds))).stream()
                    .collect(Collectors.toMap(SysDept::getId, SysDept::getDeptName, (left, right) -> left));
            boolean anyChildScope = loadedRoles.stream().anyMatch(role -> DataScopeType.fromCode(role.getDataScope()) == DataScopeType.DEPT_AND_CHILD);
            this.subtrees = !anyChildScope || deptIds.isEmpty() ? Map.of() : deptMapper.selectDescendants(deptIds).stream()
                    .collect(Collectors.groupingBy(DeptDescendant::getAncestorId, Collectors.mapping(DeptDescendant::getDeptId, Collectors.toSet())));
            var customRoleIds = loadedRoles.stream().filter(role -> DataScopeType.fromCode(role.getDataScope()) == DataScopeType.CUSTOM)
                    .map(SysRole::getId).toList();
            this.customDepts = customRoleIds.isEmpty() ? Map.of() : deptMapper.selectRoleDepts(customRoleIds).stream()
                    .collect(Collectors.groupingBy(SysRoleDept::getRoleId, Collectors.mapping(SysRoleDept::getDeptId, Collectors.toSet())));
        }

        private LoginUser build(SysUser user) {
            var roleIds = roleIdsByUser.getOrDefault(user.getId(), List.of());
            var assigned = roleIds.stream().map(roles::get).filter(Objects::nonNull).toList();
            Set<String> permissions = new HashSet<>();
            roleIds.forEach(id -> permissions.addAll(permissionsByRole.getOrDefault(id, Set.of())));
            return assemble(user, assigned, permissions, user.getDeptId() == null ? null : deptNames.get(user.getDeptId()),
                    resolveDataScope(user, assigned,
                            deptId -> subtrees.getOrDefault(deptId, Set.of(deptId)),
                            ids -> ids.stream().flatMap(id -> customDepts.getOrDefault(id, Set.of()).stream()).collect(Collectors.toSet())));
        }
    }

    private LoginUser buildLoginUser(SysUser user) {
        List<SysRole> assignedRoles = safeRoles(roleMapper.selectRolesByUserId(user.getId()));
        Set<String> permissions = LoginUser.isSuperAdmin(user.getId()) ? Set.of() : menuMapper.selectPermsByUserId(user.getId());

        String deptName = null;
        if (user.getDeptId() != null) {
            deptName = deptMapper.selectDeptNameById(user.getDeptId());
        }

        DataScopeResolution dataScope = resolveDataScope(user, assignedRoles, this::resolveDeptAndChildren, this::resolveCustomDeptIds);
        return assemble(user, assignedRoles, permissions, deptName, dataScope);
    }

    private static LoginUser assemble(SysUser user, List<SysRole> assignedRoles, Set<String> menuPermissions,
                                      String deptName, DataScopeResolution dataScope) {
        Set<String> roles = assignedRoles.stream()
                .map(SysRole::getRoleKey)
                .filter(roleKey -> roleKey != null && !roleKey.isBlank())
                .collect(Collectors.toSet());

        Set<String> permissions;
        if (LoginUser.isSuperAdmin(user.getId())) {
            permissions = Set.of("*:*:*");
        } else {
            permissions = menuPermissions;
        }

        return new LoginUser()
                .setUserId(user.getId())
                .setUsername(user.getUsername())
                .setNickname(user.getNickname())
                .setPassword(user.getPassword())
                .setDeptId(user.getDeptId())
                .setDeptName(deptName)
                .setStatus(user.getStatus())
                .setPwdResetRequired(Integer.valueOf(1).equals(user.getPwdResetRequired()))
                .setRoles(roles)
                .setPermissions(permissions)
                .setDataScope(dataScope.type().getCode())
                .setDeptIds(dataScope.deptIds());
    }

    private List<SysRole> safeRoles(List<SysRole> roles) {
        return roles == null ? Collections.emptyList() : roles;
    }

    private static DataScopeResolution resolveDataScope(SysUser user, List<SysRole> assignedRoles,
                                                        Function<Long, Set<Long>> deptAndChildren,
                                                        Function<List<Long>, Set<Long>> customDeptIds) {
        if (LoginUser.isSuperAdmin(user.getId())) {
            return new DataScopeResolution(DataScopeType.ALL, Collections.emptySet());
        }

        Set<Long> deptIds = new LinkedHashSet<>();
        List<Long> customRoleIds = new ArrayList<>();
        for (SysRole role : assignedRoles) {
            DataScopeType roleScope = DataScopeType.fromCode(role.getDataScope());
            switch (roleScope) {
                case ALL -> {
                    return new DataScopeResolution(DataScopeType.ALL, Collections.emptySet());
                }
                case DEPT -> addDeptId(deptIds, user.getDeptId());
                case DEPT_AND_CHILD -> {
                    if (user.getDeptId() != null) {
                        deptIds.addAll(deptAndChildren.apply(user.getDeptId()));
                    }
                }
                case CUSTOM -> customRoleIds.add(role.getId());
                default -> {
                    // SELF/DEFAULT do not add cross-user departments.
                }
            }
        }

        if (!customRoleIds.isEmpty()) {
            deptIds.addAll(customDeptIds.apply(customRoleIds));
        }
        if (!deptIds.isEmpty()) {
            return new DataScopeResolution(DataScopeType.CUSTOM, deptIds);
        }
        return new DataScopeResolution(DataScopeType.SELF, Collections.emptySet());
    }

    private Set<Long> resolveDeptAndChildren(Long deptId) {
        if (deptId == null) {
            return Collections.emptySet();
        }
        Set<Long> deptIds = deptMapper.selectChildDeptIds(deptId);
        return deptIds == null || deptIds.isEmpty() ? Set.of(deptId) : deptIds;
    }

    private Set<Long> resolveCustomDeptIds(List<Long> roleIds) {
        if (roleIds.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> deptIds = deptMapper.selectDeptIdsByRoleIds(roleIds);
        return deptIds == null ? Collections.emptySet() : deptIds;
    }

    private static void addDeptId(Set<Long> deptIds, Long deptId) {
        if (deptId != null) {
            deptIds.add(deptId);
        }
    }

    private record DataScopeResolution(DataScopeType type, Set<Long> deptIds) {
    }
}
