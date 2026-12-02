package com.alpha.system.service.impl;

import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.orm.aspect.DataScopeAspect;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.system.controller.SysRoleController;
import com.alpha.system.convert.RoleConvert;
import com.alpha.system.domain.SysRole;
import com.alpha.system.mapper.SysRoleDeptMapper;
import com.alpha.system.mapper.SysRoleMapper;
import com.alpha.system.mapper.SysRoleMenuMapper;
import com.alpha.system.mapper.SysUserRoleMapper;
import com.alpha.system.security.RoleDelegationPolicy;
import com.alpha.system.service.ISysDeptService;
import com.alpha.system.service.ISysMenuService;
import com.alpha.system.service.ISysRoleService;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.mockito.stubbing.Answer;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.context.ApplicationEventPublisher;

import java.util.LinkedHashSet;
import java.util.List;

import static com.alpha.system.domain.table.SysRoleTableDef.SYS_ROLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 角色按 id 读写与列表同一数据范围：范围外即不存在（404），不读不改。
 */
class RoleScopeByIdTest {

    private final SysRoleMapper roleMapper = mock(SysRoleMapper.class);
    private final RoleDelegationPolicy delegation = mock(RoleDelegationPolicy.class);
    private final SysRoleServiceImpl service = spy(new SysRoleServiceImpl(roleMapper, mock(SysRoleMenuMapper.class),
            mock(SysRoleDeptMapper.class), mock(SysUserRoleMapper.class), mock(ApplicationEventPublisher.class), delegation));

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void readingARoleOutsideTheDataScopeIsNotFound() {
        UserContext.setUser(deptManager());
        doReturn(role(7L)).when(service).getById(7L);
        doAnswer(onlyUnscoped(role(7L), null)).when(service).getOne(any(QueryWrapper.class));

        assertNotFound(() -> scoped(service).selectRoleById(7L));
    }

    @Test
    void readingARoleInsideTheDataScopeReturnsIt() {
        UserContext.setUser(selfUser());
        var visible = role(7L);
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        doReturn(visible).when(service).getOne(query.capture());

        assertThat(scoped(service).selectRoleById(7L)).isSameAs(visible);

        assertThat(sql(query.getValue())).contains("\"id\" = 7").contains("\"sys_role\".\"create_by\" = 9");
    }

    @Test
    void allRolesAreLimitedToTheDataScope() {
        UserContext.setUser(deptManager());
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        doReturn(List.of()).when(service).list(query.capture());

        scoped(service).selectAllRoles();

        assertThat(sql(query.getValue())).contains("\"status\" = 1").contains("\"sys_role\".\"dept_id\" IN (10, 11)");
    }

    @Test
    void updatingARoleOutsideTheDataScopeIsNotFound() {
        UserContext.setUser(deptManager());
        doReturn(role(7L)).when(service).getById(7L);
        doAnswer(onlyUnscoped(role(7L), null)).when(service).getOne(any(QueryWrapper.class));
        var update = role(7L);
        update.setRoleName("x");
        update.setRoleKey("x");

        assertNotFound(() -> scoped(service).updateRole(update, null, null));
        assertNotFound(() -> scoped(service).updateStatus(7L, 0));
        assertNotFound(() -> scoped(service).updateDataScope(7L, DataScopeType.SELF.getCode(), null));

        verify(service, never()).updateById(any());
    }

    @Test
    void deletingARoleOutsideTheDataScopeDeletesNothing() {
        UserContext.setUser(deptManager());
        doReturn(List.of(role(7L), role(8L))).when(service).listByIds(any());
        doAnswer(onlyUnscoped(List.of(role(7L), role(8L)), List.of(role(7L)))).when(service).list(any(QueryWrapper.class));

        assertNotFound(() -> scoped(service).deleteRoleByIds(List.of(7L, 8L)));

        verify(service, never()).removeByIds(any());
    }

    @Test
    void roleMenusAndDeptsRequireAVisibleRole() {
        ISysRoleService roles = mock(ISysRoleService.class);
        ISysMenuService menus = mock(ISysMenuService.class);
        ISysDeptService depts = mock(ISysDeptService.class);
        when(roles.selectRoleById(7L)).thenThrow(new BizException(com.alpha.framework.enums.ResultCode.DATA_NOT_FOUND));
        var controller = new SysRoleController(roles, menus, depts, mock(RoleConvert.class));

        assertNotFound(() -> controller.getRoleMenus(7L));
        assertNotFound(() -> controller.getRoleDepts(7L));

        verifyNoInteractions(menus, depts);
    }

    private static void assertNotFound(Executable call) {
        assertThatThrownBy(call::execute).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.getCode()).isEqualTo(404));
    }

    /**
     * 模拟属于 dept 20 的行：带数据范围条件的查询看不到它
     */
    private static Answer<Object> onlyUnscoped(Object unscoped, Object scoped) {
        return call -> sql(call.getArgument(0)).contains("\"dept_id\" IN (10, 11)") ? scoped : unscoped;
    }

    private static <T> T scoped(T target) {
        var factory = new AspectJProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAspect(new DataScopeAspect());
        return factory.getProxy();
    }

    private static SysRole role(long id) {
        var role = new SysRole();
        role.setId(id);
        role.setRoleName("r" + id);
        role.setRoleKey("k" + id);
        role.setDataScope(DataScopeType.SELF.getCode());
        return role;
    }

    private static String sql(QueryWrapper query) {
        return query.from(SYS_ROLE).toSQL(DbType.POSTGRE_SQL);
    }

    private static LoginUser selfUser() {
        return new LoginUser().setUserId(9L).setUsername("alice").setDeptId(10L)
                .setDataScope(DataScopeType.SELF.getCode());
    }

    private static LoginUser deptManager() {
        return new LoginUser().setUserId(9L).setUsername("alice").setDeptId(10L)
                .setDeptIds(new LinkedHashSet<>(List.of(10L, 11L)))
                .setDataScope(DataScopeType.CUSTOM.getCode());
    }
}
