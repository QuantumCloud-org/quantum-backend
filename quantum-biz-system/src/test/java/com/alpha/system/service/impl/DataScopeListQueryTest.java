package com.alpha.system.service.impl;

import com.alpha.system.config.SystemLogProperties;
import com.alpha.file.config.FileProperties;
import com.alpha.file.service.FileStorageService;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.logging.dto.LogPageQuery;
import com.alpha.logging.entity.SysOperLog;
import com.alpha.orm.aspect.DataScopeAspect;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.orm.permission.SystemDataScope;
import com.alpha.security.config.SecurityProperties;
import com.alpha.system.config.SystemUserProperties;
import com.alpha.system.domain.SysDept;
import com.alpha.system.domain.SysLoginLog;
import com.alpha.system.dto.request.LoginLogQuery;
import com.alpha.system.dto.request.RoleQuery;
import com.alpha.system.dto.request.SysFileQuery;
import com.alpha.system.dto.request.UserQuery;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysLoginLogMapper;
import com.alpha.system.mapper.SysOperLogMapper;
import com.alpha.system.mapper.SysRoleDeptMapper;
import com.alpha.system.mapper.SysRoleMapper;
import com.alpha.system.mapper.SysRoleMenuMapper;
import com.alpha.system.mapper.SysUserMapper;
import com.alpha.system.mapper.SysUserRoleMapper;
import com.alpha.system.security.LoginFailureLimiter;
import com.alpha.system.security.RoleDelegationPolicy;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.core.table.TableDef;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.alpha.logging.entity.table.SysOperLogTableDef.SYS_OPER_LOG;
import static com.alpha.system.domain.table.SysDeptTableDef.SYS_DEPT;
import static com.alpha.system.domain.table.SysFileTableDef.SYS_FILE;
import static com.alpha.system.domain.table.SysLoginLogTableDef.SYS_LOGIN_LOG;
import static com.alpha.system.domain.table.SysRoleTableDef.SYS_ROLE;
import static com.alpha.system.domain.table.SysUserTableDef.SYS_USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/**
 * 列表查询经 Spring AOP 代理调用时，@DataScope 上下文真正落到 SQL 上。
 */
class DataScopeListQueryTest {

    private static final String SCOPED_USERNAMES = "SELECT \"username\" FROM \"sys_user\" WHERE \"sys_user\".\"dept_id\" IN (10, 11)";

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void userListIsLimitedToScopedDepartmentsAndHidesSuperAdmin() {
        UserContext.setUser(deptManager());

        assertThat(sql(userPageQuery(), SYS_USER))
                .contains("\"dept_id\" IN (10, 11)")
                .contains("\"id\" != 1");
    }

    @Test
    void userListAlwaysIncludesTheCurrentUser() {
        UserContext.setUser(deptManager());

        assertThat(sql(userPageQuery(), SYS_USER)).contains("(\"sys_user\".\"dept_id\" IN (10, 11) OR \"id\" = 9)");
    }

    @Test
    void superAdminSeesAllUsers() {
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));

        assertThat(userPageQuery().hasCondition()).isFalse();
    }

    @Test
    void deptTreeIsLimitedToScopedDepartments() {
        UserContext.setUser(deptManager());
        var service = spy(new SysDeptServiceImpl(mock(SysDeptMapper.class), mock(SysUserMapper.class),
                mock(ApplicationEventPublisher.class)));
        doReturn(List.of()).when(service).list(any(QueryWrapper.class));

        scoped(service).selectDeptTree(new SysDept());

        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service).list(query.capture());
        assertThat(sql(query.getValue(), SYS_DEPT)).contains("\"id\" IN (10, 11)");
    }

    @Test
    void selfScopeDeptTreeShowsOwnDeptAndDeptsCreatedByTheUser() {
        UserContext.setUser(new LoginUser().setUserId(9L).setUsername("alice").setDeptId(10L)
                .setDataScope(DataScopeType.SELF.getCode()));

        var query = new SysDept();
        query.setStatus(1);

        assertThat(deptTreeQuery(query))
                .contains("(\"sys_dept\".\"create_by\" = 9 OR \"id\" = 10) AND \"status\" = 1");
    }

    @Test
    void customScopeDeptTreeDoesNotAddTheOwnDept() {
        UserContext.setUser(deptManager());

        assertThat(deptTreeQuery(new SysDept())).doesNotContain(" OR ");
    }

    private String deptTreeQuery(SysDept filter) {
        var service = spy(new SysDeptServiceImpl(mock(SysDeptMapper.class), mock(SysUserMapper.class),
                mock(ApplicationEventPublisher.class)));
        doReturn(List.of()).when(service).list(any(QueryWrapper.class));
        scoped(service).selectDeptTree(filter);
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service).list(query.capture());
        return sql(query.getValue(), SYS_DEPT);
    }

    @Test
    void rolePageIsLimitedToScopedDepartments() {
        UserContext.setUser(deptManager());

        assertThat(sql(rolePageQuery(), SYS_ROLE)).contains("\"sys_role\".\"dept_id\" IN (10, 11)").doesNotContain("sys_user");
    }

    @Test
    void selfScopeRolePageShowsRolesCreatedByTheUser() {
        UserContext.setUser(selfUser());

        assertThat(sql(rolePageQuery(), SYS_ROLE)).contains("\"sys_role\".\"create_by\" = 9").doesNotContain("dept_id");
    }

    @Test
    void filePageIsLimitedToScopedDepartments() {
        UserContext.setUser(deptManager());

        assertThat(sql(filePageQuery(), SYS_FILE)).contains("\"sys_file\".\"dept_id\" IN (10, 11)").doesNotContain("sys_user");
    }

    @Test
    void selfScopeFilePageShowsFilesCreatedByTheUser() {
        UserContext.setUser(selfUser());

        assertThat(sql(filePageQuery(), SYS_FILE)).contains("\"sys_file\".\"create_by\" = 9").doesNotContain("dept_id");
    }

    @Test
    void operLogPageIsLimitedToScopedDepartments() {
        UserContext.setUser(deptManager());

        assertThat(sql(operLogPageQuery(), SYS_OPER_LOG)).contains("\"sys_oper_log\".\"dept_id\" IN (10, 11)").doesNotContain("sys_user");
    }

    @Test
    void selfScopeOperLogPageShowsTheUsersOwnOperations() {
        UserContext.setUser(selfUser());

        assertThat(sql(operLogPageQuery(), SYS_OPER_LOG)).contains("\"sys_oper_log\".\"oper_user_id\" = 9").doesNotContain("dept_id");
    }

    @Test
    void superAdminRoleAndFilePagesAreNotRestricted() {
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));

        assertThat(rolePageQuery().hasCondition()).isFalse();
        assertThat(filePageQuery().hasCondition()).isFalse();
    }

    @Test
    void loginLogPageShowsOnlyLoginsOfScopedUsers() {
        UserContext.setUser(deptManager());

        assertThat(sql(loginLogPageQuery(), SYS_LOGIN_LOG)).contains("\"username\" IN (" + SCOPED_USERNAMES + ")");
    }

    @Test
    void selfScopeLimitsLogsToTheCurrentUser() {
        UserContext.setUser(selfUser());

        assertThat(sql(loginLogPageQuery(), SYS_LOGIN_LOG))
                .contains("\"username\" IN (SELECT \"username\" FROM \"sys_user\" WHERE \"sys_user\".\"id\" = 9)");
    }

    @Test
    void superAdminLogQueriesAreNotRestricted() {
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));

        assertThat(sql(operLogPageQuery(), SYS_OPER_LOG)).doesNotContain("dept_id");
        assertThat(sql(loginLogPageQuery(), SYS_LOGIN_LOG)).doesNotContain("sys_user");
    }

    @Test
    void systemEscapeHatchStillSeesAllUsers() {
        UserContext.setUser(deptManager());

        assertThat(SystemDataScope.execute(() -> userPageQuery().hasCondition())).isFalse();
    }

    @Test
    void userListWithoutDataScopeContextFailsClosed() {
        UserContext.setUser(deptManager());
        var service = userService();
        AtomicReference<QueryWrapper> captured = capturePage(service);

        service.selectUserPage(new UserQuery());

        assertThat(sql(captured.get(), SYS_USER)).contains("1 = 0").doesNotContain("\"id\" = 9");
    }

    @Test
    void filePageWithoutDataScopeContextFailsClosed() {
        UserContext.setUser(deptManager());
        var service = spy(new SysFileServiceImpl(mock(FileStorageService.class), mock(PlatformTransactionManager.class), new FileProperties()));
        var captured = capturePage(service);

        service.selectFilePage(new SysFileQuery());

        assertThat(sql(captured.get(), SYS_FILE)).contains("1 = 0").doesNotContain("sys_user");
    }

    @Test
    void logPagesWithoutDataScopeContextFailClosed() {
        UserContext.setUser(deptManager());
        var mapper = mock(SysLoginLogMapper.class);

        new SysLoginLogServiceImpl(mapper, mock(TaskExecutor.class), new SystemLogProperties()).selectLoginLogPage(new LoginLogQuery());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Page<SysLoginLog>> page = ArgumentCaptor.forClass(Page.class);
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).paginate(page.capture(), query.capture());
        assertThat(sql(query.getValue(), SYS_LOGIN_LOG))
                .containsPattern("\"username\" IN \\(SELECT \"username\" FROM \"sys_user\" WHERE\\s+1 = 0\\s*\\)");
    }

    private QueryWrapper userPageQuery() {
        var service = userService();
        AtomicReference<QueryWrapper> captured = capturePage(service);
        scoped(service).selectUserPage(new UserQuery());
        return captured.get();
    }

    private static SysUserServiceImpl userService() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        return spy(new SysUserServiceImpl(mock(SysUserMapper.class), mock(SysDeptMapper.class),
                mock(SysUserRoleMapper.class), encoder, new SecurityProperties(), mock(ApplicationEventPublisher.class),
                Validation.buildDefaultValidatorFactory().getValidator(), mock(RoleDelegationPolicy.class),
                mock(LoginFailureLimiter.class), new SystemUserProperties()));
    }

    private QueryWrapper rolePageQuery() {
        var service = spy(new SysRoleServiceImpl(mock(SysRoleMapper.class), mock(SysRoleMenuMapper.class),
                mock(SysRoleDeptMapper.class), mock(SysUserRoleMapper.class), mock(ApplicationEventPublisher.class),
                mock(RoleDelegationPolicy.class)));
        var captured = capturePage(service);
        scoped(service).selectRolePage(new RoleQuery());
        return captured.get();
    }

    private QueryWrapper filePageQuery() {
        var service = spy(new SysFileServiceImpl(mock(FileStorageService.class), mock(PlatformTransactionManager.class), new FileProperties()));
        var captured = capturePage(service);
        scoped(service).selectFilePage(new SysFileQuery());
        return captured.get();
    }

    private QueryWrapper operLogPageQuery() {
        var mapper = mock(SysOperLogMapper.class);
        scoped(new SysOperLogServiceImpl(mapper, new SystemLogProperties())).selectOperLogPage(new SysOperLog(), new LogPageQuery());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Page<SysOperLog>> page = ArgumentCaptor.forClass(Page.class);
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).paginate(page.capture(), query.capture());
        return query.getValue();
    }

    private QueryWrapper loginLogPageQuery() {
        var mapper = mock(SysLoginLogMapper.class);
        scoped(new SysLoginLogServiceImpl(mapper, mock(TaskExecutor.class), new SystemLogProperties())).selectLoginLogPage(new LoginLogQuery());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Page<SysLoginLog>> page = ArgumentCaptor.forClass(Page.class);
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).paginate(page.capture(), query.capture());
        return query.getValue();
    }

    private static AtomicReference<QueryWrapper> capturePage(com.mybatisflex.core.service.IService<?> service) {
        AtomicReference<QueryWrapper> captured = new AtomicReference<>();
        doAnswer(call -> {
            captured.set(call.getArgument(1));
            return call.getArgument(0);
        }).when(service).page(any(Page.class), any(QueryWrapper.class));
        return captured;
    }

    private static String sql(QueryWrapper query, TableDef table) {
        return query.from(table).toSQL(DbType.POSTGRE_SQL);
    }

    private static <T> T scoped(T target) {
        var factory = new AspectJProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAspect(new DataScopeAspect());
        return factory.getProxy();
    }

    private static LoginUser selfUser() {
        return new LoginUser().setUserId(9L).setUsername("alice").setDeptId(10L)
                .setDataScope(DataScopeType.SELF.getCode());
    }

    private static LoginUser deptManager() {
        return new LoginUser()
                .setUserId(9L)
                .setUsername("alice")
                .setDeptId(10L)
                .setDeptIds(new LinkedHashSet<>(List.of(10L, 11L)))
                .setDataScope(DataScopeType.CUSTOM.getCode());
    }
}
