package com.alpha.system.service.impl;

import com.alpha.file.util.ExcelUtil.ReadRow;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.security.config.SecurityProperties;
import com.alpha.system.config.SystemUserProperties;
import com.alpha.system.domain.SysUser;
import com.alpha.system.dto.request.UserImportRequest;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysUserMapper;
import com.alpha.system.mapper.SysUserRoleMapper;
import com.alpha.system.security.LoginFailureLimiter;
import com.alpha.system.security.RoleDelegationPolicy;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理员代设的密码（新建、重置、导入）都必须在用户首次登录时强制修改。
 */
class SysUserServiceImplPwdResetTest {

    private final SysUserMapper userMapper = mock(SysUserMapper.class);
    private SysUserServiceImpl service;

    @BeforeEach
    void setUp() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        RoleDelegationPolicy delegation = mock(RoleDelegationPolicy.class);
        when(delegation.prepareAssignments(any(), any())).thenReturn(mock(RoleDelegationPolicy.Assignments.class));
        when(encoder.encode(any())).thenReturn("{bcrypt}encoded");
        service = spy(new SysUserServiceImpl(userMapper, mock(SysDeptMapper.class), mock(SysUserRoleMapper.class),
                encoder, new SecurityProperties(), mock(ApplicationEventPublisher.class),
                Validation.buildDefaultValidatorFactory().getValidator(), delegation,
                mock(LoginFailureLimiter.class), new SystemUserProperties()));
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void createdUserMustChangePassword() {
        doReturn(true).when(service).save(any(SysUser.class));
        when(userMapper.checkUsernameExists("alice")).thenReturn(false);
        var user = new SysUser();
        user.setUsername("alice");
        user.setPassword("Init@12345");
        user.setDeptId(10L);

        service.insertUser(user, List.of(2L));

        assertThat(saved().getPwdResetRequired()).isEqualTo(1);
    }

    @Test
    void resetPasswordMarksTheUserForAChange() {
        var stored = new SysUser();
        stored.setId(2L);
        doReturn(stored).when(service).getById(2L);
        doReturn(true).when(service).updateById(any(SysUser.class));

        service.resetPassword(2L, 1L, "Reset@12345");

        var captor = ArgumentCaptor.forClass(SysUser.class);
        verify(service).updateById(captor.capture());
        assertThat(captor.getValue().getPwdResetRequired()).isEqualTo(1);
    }

    @Test
    void importedUserMustChangeTheInitialPassword() {
        doReturn(true).when(service).saveBatch(anyCollection(), anyInt());
        var row = new UserImportRequest();
        row.setUsername("carol");
        row.setNickname("carol");
        row.setPhone("13800000003");
        row.setEmail("carol@example.com");
        row.setSex(2);
        row.setDeptId(10L);
        row.setStatus(1);
        row.setRoleIds(List.of(2L));

        service.importUsers(List.of(new ReadRow<>(2, row, null)), false);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Collection<SysUser>> captor = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(service).saveBatch(captor.capture(), anyInt());
        assertThat(captor.getValue()).singleElement().satisfies(user -> assertThat(user.getPwdResetRequired()).isEqualTo(1));
    }

    private SysUser saved() {
        var captor = ArgumentCaptor.forClass(SysUser.class);
        verify(service).save(captor.capture());
        return captor.getValue();
    }
}
