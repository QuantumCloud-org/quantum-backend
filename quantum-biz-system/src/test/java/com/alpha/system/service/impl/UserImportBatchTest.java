package com.alpha.system.service.impl;

import com.alpha.file.util.ExcelUtil.ReadRow;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.security.config.SecurityProperties;
import com.alpha.system.config.SystemUserProperties;
import com.alpha.system.domain.SysRole;
import com.alpha.system.domain.SysUser;
import com.alpha.system.domain.SysUserRole;
import com.alpha.system.dto.request.UserImportRequest;
import com.alpha.system.dto.response.ImportRowResult;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysMenuMapper;
import com.alpha.system.mapper.SysRoleMapper;
import com.alpha.system.mapper.SysUserMapper;
import com.alpha.system.mapper.SysUserRoleMapper;
import com.alpha.system.security.LoginFailureLimiter;
import com.alpha.system.security.RoleDelegationPolicy;
import com.alpha.system.security.UserImportException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 导入 1000 行：密码只编码一次、委派校验常数次查询、用户与角色关联批量写入，逐行错误报告不变。
 */
class UserImportBatchTest {

    private static final java.util.concurrent.atomic.AtomicInteger PHONES = new java.util.concurrent.atomic.AtomicInteger();

    private final SysUserMapper users = mock(SysUserMapper.class);
    private final SysUserRoleMapper userRoles = mock(SysUserRoleMapper.class);
    private final SysRoleMapper roles = mock(SysRoleMapper.class);
    private final SysDeptMapper departments = mock(SysDeptMapper.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final List<SysUser> saved = new ArrayList<>();
    private final SystemUserProperties limits = new SystemUserProperties();
    private final SysUserServiceImpl service = spy(new SysUserServiceImpl(users, departments, userRoles, encoder,
            new SecurityProperties(), mock(ApplicationEventPublisher.class),
            Validation.buildDefaultValidatorFactory().getValidator(),
            new RoleDelegationPolicy(roles, mock(SysMenuMapper.class), departments), mock(LoginFailureLimiter.class), limits));

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void thousandNewRowsEncodeOnceCheckDelegationOnceAndInsertInBatches() {
        UserContext.setUser(deptManager());
        stubRoles(role(2L, DataScopeType.DEPT_AND_CHILD), role(3L, DataScopeType.CUSTOM));
        var rows = new ArrayList<ReadRow<UserImportRequest>>();
        for (int i = 0; i < 1000; i++) {
            rows.add(new ReadRow<>(i + 2, request("user" + i, List.of(2L, 3L)), null));
        }

        List<ImportRowResult> results = service.importUsers(rows, false);

        assertThat(results).hasSize(1000).allMatch(ImportRowResult::success);
        verify(encoder, times(1)).encode(any());
        verify(users, times(1)).selectListByQuery(any());
        verify(roles, times(1)).selectListByIds(any());
        verify(roles, times(1)).selectRolePermissions(any());
        verify(departments, times(1)).selectRoleDepts(any());
        verify(departments, times(1)).selectDescendants(any());
        verify(service, never()).save(any(SysUser.class));
        verify(service, times(1)).saveBatch(anyCollection(), anyInt());
        verify(userRoles, never()).batchInsert(any(), any());
        // 2000 条关联按 500 分片
        verify(userRoles, times(4)).insertLinks(any());
        assertThat(saved).hasSize(1000).allSatisfy(user -> {
            assertThat(user.getId()).isNotNull();
            assertThat(user.getPassword()).isEqualTo("encoded");
            assertThat(user.getPwdResetRequired()).isEqualTo(1);
        });
        assertThat(saved.stream().map(SysUser::getId).distinct()).hasSize(1000);
    }

    @Test
    void roleLinksPointAtThePregeneratedUserIds() {
        UserContext.setUser(deptManager());
        stubRoles(role(2L, DataScopeType.DEPT_AND_CHILD), role(3L, DataScopeType.CUSTOM));
        var links = new ArrayList<SysUserRole>();
        doAnswer(call -> {
            links.addAll(call.getArgument(0));
            return links.size();
        }).when(userRoles).insertLinks(any());

        service.importUsers(List.of(new ReadRow<>(2, request("alice", List.of(2L, 3L)), null)), false);

        Long id = saved.getFirst().getId();
        assertThat(links).extracting(SysUserRole::getUserId, SysUserRole::getRoleId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(id, 2L), org.assertj.core.groups.Tuple.tuple(id, 3L));
    }

    @Test
    void rowErrorsAreReportedPerRowAndNothingIsInserted() {
        UserContext.setUser(deptManager());
        stubRoles(role(2L, DataScopeType.DEPT_AND_CHILD), role(9L, DataScopeType.ALL));
        var taken = new SysUser();
        taken.setId(50L);
        taken.setUsername("taken");
        taken.setPhone("13900000000");
        when(users.selectListByQuery(any())).thenReturn(List.of(taken));
        var duplicatePhone = request("bob", List.of(2L));
        duplicatePhone.setPhone("13900000000");
        var rows = List.of(
                new ReadRow<>(2, request("alice", List.of(2L)), null),
                new ReadRow<>(3, duplicatePhone, null),
                new ReadRow<>(4, request("carol", List.of(9L)), null),
                new ReadRow<>(5, request("dave", List.of()), null),
                new ReadRow<>(6, request("taken", List.of(2L)), null));

        assertThatThrownBy(() -> service.importUsers(rows, false))
                .isInstanceOfSatisfying(UserImportException.class, e -> assertThat(e.getRows())
                        .extracting(ImportRowResult::row, ImportRowResult::message)
                        .containsExactly(
                                org.assertj.core.groups.Tuple.tuple(3, "手机号已存在"),
                                org.assertj.core.groups.Tuple.tuple(4, "无权委派该角色、权限或部门"),
                                org.assertj.core.groups.Tuple.tuple(5, "请至少选择一个角色"),
                                org.assertj.core.groups.Tuple.tuple(6, "用户名已存在")));
        verify(service, never()).saveBatch(anyCollection(), anyInt());
        verify(userRoles, never()).insertLinks(any());
    }

    @Test
    void duplicateUsernamesInsideTheFileAreStillRejected() {
        UserContext.setUser(deptManager());
        stubRoles(role(2L, DataScopeType.DEPT_AND_CHILD));
        var rows = List.of(
                new ReadRow<>(2, request("alice", List.of(2L)), null),
                new ReadRow<>(3, request("alice", List.of(2L)), null));

        assertThatThrownBy(() -> service.importUsers(rows, false))
                .isInstanceOfSatisfying(UserImportException.class, e -> assertThat(e.getRows())
                        .extracting(ImportRowResult::row, ImportRowResult::message)
                        .containsExactly(org.assertj.core.groups.Tuple.tuple(3, "用户名已存在")));
    }

    @Test
    void sameNewUsernameTwiceWithUpdateSupportMergesTheLaterRowLikeSequentialImport() {
        UserContext.setUser(deptManager());
        stubRoles(role(2L, DataScopeType.DEPT_AND_CHILD), role(3L, DataScopeType.CUSTOM));
        var links = new ArrayList<SysUserRole>();
        doAnswer(call -> {
            links.addAll(call.getArgument(0));
            return links.size();
        }).when(userRoles).insertLinks(any());
        var first = request("alice", List.of(2L));
        var second = request("alice", List.of(3L));
        second.setNickname("alice2");
        second.setPhone(first.getPhone());
        second.setEmail(first.getEmail());

        List<ImportRowResult> results = service.importUsers(
                List.of(new ReadRow<>(2, first, null), new ReadRow<>(3, second, null)), true);

        assertThat(results).extracting(ImportRowResult::message).containsExactly("导入成功", "更新成功");
        assertThat(saved).singleElement().satisfies(user -> {
            assertThat(user.getNickname()).isEqualTo("alice2");
            assertThat(user.getPassword()).isEqualTo("encoded");
        });
        assertThat(links).extracting(SysUserRole::getRoleId).containsExactly(3L);
        verify(service, never()).updateById(any(SysUser.class));
    }

    @Test
    void importBeyondConfiguredLimitIsRejectedWithTheLimit() {
        limits.setImportMaxRows(2);
        UserContext.setUser(deptManager());
        stubRoles(role(2L, DataScopeType.DEPT_AND_CHILD));
        var rows = List.of(new ReadRow<>(2, request("alice", List.of(2L)), null),
                new ReadRow<>(3, request("bobby", List.of(2L)), null),
                new ReadRow<>(4, request("carol", List.of(2L)), null));

        assertThatThrownBy(() -> service.importUsers(rows, false))
                .isInstanceOf(com.alpha.framework.exception.BizException.class)
                .hasMessage("导入最多 2 行");
        assertThat(service.importMaxRows()).isEqualTo(2);
        verify(service, never()).saveBatch(anyCollection(), anyInt());
    }

    @Test
    void importAtConfiguredLimitPasses() {
        limits.setImportMaxRows(2);
        UserContext.setUser(deptManager());
        stubRoles(role(2L, DataScopeType.DEPT_AND_CHILD));
        var rows = List.of(new ReadRow<>(2, request("alice", List.of(2L)), null),
                new ReadRow<>(3, request("bobby", List.of(2L)), null));

        assertThat(service.importUsers(rows, false)).hasSize(2).allMatch(ImportRowResult::success);
    }

    private void stubRoles(SysRole... stored) {
        when(encoder.encode(any())).thenReturn("encoded");
        when(roles.selectListByIds(any())).thenReturn(List.of(stored));
        when(departments.selectRoleDepts(any())).thenReturn(List.of(
                new com.alpha.system.domain.SysRoleDept().setRoleId(3L).setDeptId(11L)));
        when(departments.selectDescendants(any())).thenReturn(List.of(
                new com.alpha.system.domain.DeptDescendant().setAncestorId(10L).setDeptId(10L),
                new com.alpha.system.domain.DeptDescendant().setAncestorId(10L).setDeptId(11L)));
        doAnswer(call -> {
            Collection<SysUser> batch = call.getArgument(0);
            saved.addAll(batch);
            return true;
        }).when(service).saveBatch(anyCollection(), anyInt());
    }

    private static UserImportRequest request(String username, List<Long> roleIds) {
        var request = new UserImportRequest();
        request.setUsername(username);
        request.setNickname(username);
        request.setPhone(String.format("138%08d", PHONES.incrementAndGet()));
        request.setEmail(username + "@example.com");
        request.setSex(1);
        request.setStatus(1);
        request.setDeptId(10L);
        request.setRoleIds(roleIds);
        return request;
    }

    private static SysRole role(Long id, DataScopeType scope) {
        var role = new SysRole();
        role.setId(id);
        role.setRoleKey("r" + id);
        role.setDataScope(scope.getCode());
        return role;
    }

    private static LoginUser deptManager() {
        return new LoginUser().setUserId(9L).setUsername("manager").setDeptId(10L)
                .setDeptIds(Set.of(10L, 11L)).setDataScope(DataScopeType.CUSTOM.getCode());
    }
}
