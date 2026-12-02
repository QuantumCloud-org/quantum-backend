package com.alpha.system.service.impl;

import com.alpha.file.util.ExcelUtil.ReadRow;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.orm.aspect.DataScopeAspect;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.orm.permission.SystemDataScope;
import com.alpha.security.config.SecurityProperties;
import com.alpha.system.config.SystemUserProperties;
import com.alpha.system.domain.SysUser;
import com.alpha.system.dto.request.UserImportRequest;
import com.alpha.system.dto.request.UserQuery;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysUserMapper;
import com.alpha.system.mapper.SysUserRoleMapper;
import com.alpha.system.security.LoginFailureLimiter;
import com.alpha.system.security.UserCacheRefreshEvent;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SysUserServiceImplSecurityTest {

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void selectUserByIdShouldRejectOutOfScopeUser() {
        SysUserServiceImpl service = spy(newService(mock(SysUserMapper.class), mock(ApplicationEventPublisher.class)));
        doReturn(user(2L, "bob", 99L)).when(service).getById(2L);
        UserContext.setUser(operator());

        assertThatThrownBy(() -> service.selectUserById(2L))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("无权");
    }

    @Test
    void systemDataScopeKeepsListAndExportOpenOnlyInsideTheExplicitScope() {
        var service = spy(newService(mock(SysUserMapper.class), mock(ApplicationEventPublisher.class)));
        var stored = user(2L, "bob", null);
        doAnswer(call -> visibleUsers(call.getArgument(0), stored)).when(service).list(any(QueryWrapper.class));
        doAnswer(call -> {
            Page<SysUser> page = call.getArgument(0);
            page.setRecords(visibleUsers(call.getArgument(1), stored));
            return page;
        }).when(service).page(any(Page.class), any(QueryWrapper.class));
        var query = new UserQuery();
        var scoped = scoped(service);

        assertThat(scoped.selectUserList(query)).isEmpty();
        assertThat(scoped.selectUserPage(query).getRecords()).isEmpty();
        assertThat(SystemDataScope.execute(() -> scoped.selectUserList(query))).containsExactly(stored);
        assertThat(SystemDataScope.execute(() -> scoped.selectUserPage(query)).getRecords()).containsExactly(stored);
        assertThat(scoped.selectUserList(query)).isEmpty();
        assertThat(scoped.selectUserPage(query).getRecords()).isEmpty();
    }

    private static SysUserServiceImpl scoped(SysUserServiceImpl target) {
        var factory = new AspectJProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAspect(new DataScopeAspect());
        return factory.getProxy();
    }

    @Test
    void deptFilterWithoutAnyChildDeptReturnsNoUsers() {
        var service = spy(newService(mock(SysUserMapper.class), mock(ApplicationEventPublisher.class)));
        var stored = user(2L, "bob", 10L);
        doAnswer(call -> {
            QueryWrapper wrapper = call.getArgument(1);
            // PostgreSQL 拒绝空 IN 列表，这里按真实数据库的语法错误模拟
            if (wrapper.toSQL(DbType.POSTGRE_SQL).contains("IN ()")) {
                throw new IllegalStateException("syntax error at or near \")\"");
            }
            Page<SysUser> page = call.getArgument(0);
            page.setRecords(visibleUsers(wrapper, stored));
            return page;
        }).when(service).page(any(Page.class), any(QueryWrapper.class));
        UserContext.setUser(admin());
        var query = new UserQuery();
        query.setDeptId(99L);

        assertThat(service.selectUserPage(query).getRecords()).isEmpty();
    }

    private static List<SysUser> visibleUsers(QueryWrapper wrapper, SysUser stored) {
        return wrapper.hasCondition() ? List.of() : List.of(stored);
    }

    @Test
    void importUsersShouldRejectOutOfScopeUpdate() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysUserServiceImpl service = spy(newService(userMapper, mock(ApplicationEventPublisher.class)));
        when(userMapper.selectListByQuery(any())).thenReturn(List.of(user(2L, "bob", 99L)));
        doReturn(true).when(service).updateById(any(SysUser.class));
        UserContext.setUser(operator());

        assertThatThrownBy(() -> service.importUsers(importRows(importUser("bob", "13800000001", "bob@example.com")), true))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("无权");
    }

    @Test
    void importUsersShouldRejectDuplicatePhoneOnCreate() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysUserServiceImpl service = spy(newService(userMapper, mock(ApplicationEventPublisher.class)));
        when(userMapper.checkUsernameExists("alice")).thenReturn(false);
        SysUser duplicate = user(2L, "bob", 10L);
        duplicate.setPhone("13800000001");
        when(userMapper.selectListByQuery(any())).thenReturn(List.of(duplicate));
        doReturn(true).when(service).save(any(SysUser.class));
        UserContext.setUser(operator());

        assertThatThrownBy(() -> service.importUsers(importRows(importUser("alice", "13800000001", "alice@example.com")), false))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("手机号已存在");
    }

    @Test
    void importUsersShouldPublishCacheRefreshEventAfterUpdate() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        SysUserServiceImpl service = spy(newService(userMapper, publisher));
        when(userMapper.selectListByQuery(any())).thenReturn(List.of(user(2L, "bob", 10L)));
        when(userMapper.checkPhoneExists("13800000001", 2L)).thenReturn(false);
        when(userMapper.checkEmailExists("bob@example.com", 2L)).thenReturn(false);
        doReturn(true).when(service).updateById(any(SysUser.class));
        UserContext.setUser(operator());

        service.importUsers(importRows(importUser("bob", "13800000001", "bob@example.com")), true);

        verify(publisher).publishEvent(new UserCacheRefreshEvent(Set.of(2L)));
    }

    @Test
    void importUsersShouldRejectInvalidPhoneByCreateContract() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysUserRoleMapper userRoleMapper = mock(SysUserRoleMapper.class);
        SysUserServiceImpl service = spy(newService(userMapper, userRoleMapper, mock(ApplicationEventPublisher.class)));
        UserContext.setUser(operator());

        assertThatThrownBy(() -> service.importUsers(importRows(importRequest("alice", "bad-phone", "alice@example.com", 10L, List.of(2L))), false))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("手机号格式不正确");

        verify(service, never()).saveBatch(org.mockito.ArgumentMatchers.anyCollection(), org.mockito.ArgumentMatchers.anyInt());
        verify(userRoleMapper, never()).insertLinks(any());
    }

    @Test
    void importUsersShouldPersistRoleRelationsOnCreate() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysUserRoleMapper userRoleMapper = mock(SysUserRoleMapper.class);
        SysUserServiceImpl service = spy(newService(userMapper, userRoleMapper, mock(ApplicationEventPublisher.class)));
        when(userMapper.checkUsernameExists("alice")).thenReturn(false);
        when(userMapper.checkPhoneExists("13800000002", 0L)).thenReturn(false);
        when(userMapper.checkEmailExists("alice@example.com", 0L)).thenReturn(false);
        doReturn(true).when(service).saveBatch(org.mockito.ArgumentMatchers.anyCollection(), org.mockito.ArgumentMatchers.anyInt());
        var links = org.mockito.ArgumentCaptor.forClass(List.class);
        UserContext.setUser(operator());

        service.importUsers(importRows(importRequest("alice", "13800000002", "alice@example.com", 10L, List.of(2L, 3L))), false);

        verify(userRoleMapper).insertLinks(links.capture());
        assertThat(links.getValue()).extracting("roleId").containsExactly(2L, 3L);
        verify(userRoleMapper, never()).batchInsert(any(), any());
    }

    @Test
    void insertUserShouldRejectMissingAuthenticationContext() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysUserServiceImpl service = spy(newService(userMapper, mock(ApplicationEventPublisher.class)));
        SysUser user = user(20L, "alice", 10L);
        user.setPassword("Init@12345");
        user.setPhone("13800000002");
        user.setEmail("alice@example.com");
        when(userMapper.checkUsernameExists("alice")).thenReturn(false);
        when(userMapper.checkPhoneExists("13800000002", 0L)).thenReturn(false);
        when(userMapper.checkEmailExists("alice@example.com", 0L)).thenReturn(false);

        assertThatThrownBy(() -> service.insertUser(user, List.of(2L)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("未认证");
    }

    @Test
    void batchDeleteChecksAllTargetsBeforeDeletingAnyRoleMappings() {
        var roles = mock(SysUserRoleMapper.class);
        var service = spy(newService(mock(SysUserMapper.class), roles, mock(ApplicationEventPublisher.class)));
        var ids = List.of(2L, 3L);
        doReturn(List.of(user(2L, "bob", 10L), user(3L, "charlie", 99L))).when(service).listByIds(ids);
        UserContext.setUser(operator());

        assertThatThrownBy(() -> service.deleteUserByIds(ids)).isInstanceOf(BizException.class);
        org.mockito.Mockito.verifyNoInteractions(roles);
    }

    @Test
    void rejectsAnImportBeyondTheRowLimitBeforeQueryingUsers() {
        var mapper = mock(SysUserMapper.class);
        var service = newService(mapper, mock(ApplicationEventPublisher.class));
        var rows = java.util.Collections.nCopies(1001, new ReadRow<>(2, new UserImportRequest(), null));
        assertThatThrownBy(() -> service.importUsers(rows, false))
                .isInstanceOf(BizException.class).hasMessageContaining("最多 1000");
        org.mockito.Mockito.verifyNoInteractions(mapper);
    }

    private SysUserServiceImpl newService(SysUserMapper userMapper, ApplicationEventPublisher publisher) {
        return newService(userMapper, mock(SysUserRoleMapper.class), publisher);
    }

    private SysUserServiceImpl newService(SysUserMapper userMapper, SysUserRoleMapper userRoleMapper, ApplicationEventPublisher publisher) {
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        when(passwordEncoder.encode(any())).thenReturn("encoded");
        var delegation = mock(com.alpha.system.security.RoleDelegationPolicy.class);
        when(delegation.prepareAssignments(any(), any())).thenReturn(mock(com.alpha.system.security.RoleDelegationPolicy.Assignments.class));
        SecurityProperties properties = new SecurityProperties();
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        return new SysUserServiceImpl(
                userMapper,
                mock(SysDeptMapper.class),
                userRoleMapper,
                passwordEncoder,
                properties,
                publisher,
                validator,
                delegation,
                mock(LoginFailureLimiter.class),
                new SystemUserProperties()
        );
    }

    private LoginUser operator() {
        return new LoginUser()
                .setUserId(10L)
                .setUsername("operator")
                .setDeptId(10L)
                .setDeptIds(Set.of(10L))
                .setDataScope(DataScopeType.DEPT_AND_CHILD.getCode());
    }

    private LoginUser admin() {
        return new LoginUser().setUserId(1L).setUsername("admin");
    }

    private SysUser user(Long id, String username, Long deptId) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setUsername(username);
        user.setVersion(1L);
        user.setDeptId(deptId);
        return user;
    }

    private UserImportRequest importUser(String username, String phone, String email) {
        UserImportRequest user = new UserImportRequest();
        user.setUsername(username);
        user.setNickname(username);
        user.setPhone(phone);
        user.setEmail(email);
        user.setSex(1);
        user.setDeptId(10L);
        user.setStatus(1);
        user.setRoleIds(List.of(2L));
        return user;
    }

    private static List<ReadRow<UserImportRequest>> importRows(UserImportRequest request) {
        return List.of(new ReadRow<>(2, request, null));
    }

    private UserImportRequest importRequest(String username, String phone, String email, Long deptId, List<Long> roleIds) {
        UserImportRequest request = new UserImportRequest();
        request.setUsername(username);
        request.setNickname(username);
        request.setPhone(phone);
        request.setEmail(email);
        request.setSex(1);
        request.setStatus(1);
        request.setDeptId(deptId);
        request.setRoleIds(roleIds);
        return request;
    }
}
