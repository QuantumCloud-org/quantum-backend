package com.alpha.system.controller;

import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.security.config.SecurityProperties;
import com.alpha.security.service.ICaptchaService;
import com.alpha.security.token.TokenInfo;
import com.alpha.security.token.TokenService;
import com.alpha.system.convert.UserConvert;
import com.alpha.system.domain.SysUser;
import com.alpha.system.dto.response.LoginResponse;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysMenuMapper;
import com.alpha.system.mapper.SysRoleMapper;
import com.alpha.system.mapper.SysUserMapper;
import com.alpha.system.service.ISysUserService;
import com.alpha.system.service.impl.LoginServiceImpl;
import com.alpha.system.service.impl.UserDetailsServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 前端依赖登录响应、/auth/info 与会话中的 pwdResetRequired 决定是否跳转改密页。
 */
class PasswordChangeRequiredContractTest {

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @ParameterizedTest
    @CsvSource({"1, true", "0, false"})
    void sessionUserCarriesTheFlag(int stored, boolean expected) {
        var userMapper = mock(SysUserMapper.class);
        var roleMapper = mock(SysRoleMapper.class);
        when(userMapper.selectByUsername("alice")).thenReturn(user(stored));
        when(roleMapper.selectRolesByUserId(2L)).thenReturn(List.of());
        var service = new UserDetailsServiceImpl(userMapper, roleMapper, mock(SysMenuMapper.class), mock(SysDeptMapper.class));

        var loginUser = (LoginUser) service.loadUserByUsername("alice");

        assertThat(loginUser.isPwdResetRequired()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    void loginResponseCarriesTheFlag(boolean flagged) {
        var loginUser = new LoginUser().setUserId(2L).setUsername("alice").setPwdResetRequired(flagged);

        assertThat(LoginResponse.of(loginUser, new TokenInfo()).isPwdResetRequired()).isEqualTo(flagged);
    }

    @ParameterizedTest
    @CsvSource({"1, true", "0, false"})
    void authInfoCarriesTheFlag(int stored, boolean expected) {
        var userService = mock(ISysUserService.class);
        when(userService.selectUserById(2L)).thenReturn(user(stored));
        UserContext.setUser(new LoginUser().setUserId(2L).setUsername("alice"));
        var controller = new AuthController(mock(LoginServiceImpl.class), mock(ICaptchaService.class), userService,
                new UserConvert(), mock(TokenService.class), new SecurityProperties());

        assertThat(controller.info().getData().getPwdResetRequired()).isEqualTo(expected);
    }

    private static SysUser user(int pwdResetRequired) {
        var user = new SysUser();
        user.setId(2L);
        user.setUsername("alice");
        user.setPassword("{bcrypt}encoded");
        user.setStatus(1);
        user.setPwdResetRequired(pwdResetRequired);
        return user;
    }
}
