package com.alpha.system.service.impl;

import com.alpha.cache.constant.CacheKeyConstant;
import com.alpha.cache.util.LocalCacheClient;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.security.config.SecurityProperties;
import com.alpha.system.config.SystemUserProperties;
import com.alpha.system.controller.SysUserController;
import com.alpha.system.domain.SysUser;
import com.alpha.system.dto.request.ChangePasswordRequest;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysUserMapper;
import com.alpha.system.mapper.SysUserRoleMapper;
import com.alpha.system.security.ForceLogoutEvent;
import com.alpha.system.security.LoginFailureLimiter;
import com.alpha.system.security.RoleDelegationPolicy;
import com.alpha.system.service.ISysRoleService;
import com.alpha.system.service.ISysUserService;
import com.alpha.system.convert.UserConvert;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class ProfilePasswordChangeTest {

    private static final String OLD = "Old@12345";
    private static final String NEW = "New@12345";

    private final PasswordEncoder encoder = new DelegatingPasswordEncoder("bcrypt", Map.of("bcrypt", new BCryptPasswordEncoder(4)));
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
    private final LocalCacheClient cache = new LocalCacheClient();
    private final SecurityProperties properties = new SecurityProperties();
    private final LoginFailureLimiter failures = new LoginFailureLimiter(cache, properties);
    private SysUserServiceImpl service;

    @BeforeEach
    void setUp() {
        service = spy(new SysUserServiceImpl(mock(SysUserMapper.class), mock(SysDeptMapper.class), mock(SysUserRoleMapper.class),
                encoder, properties, publisher, validator, mock(RoleDelegationPolicy.class), failures, new SystemUserProperties()));
        var stored = new SysUser();
        stored.setId(2L);
        stored.setUsername("alice");
        stored.setPassword(encoder.encode(OLD));
        stored.setPwdResetRequired(1);
        stored.setVersion(3L);
        doReturn(stored).when(service).getById(2L);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void rejectsAWrongOldPassword() {
        assertThatThrownBy(() -> service.changePassword(2L, "Wrong@12345", NEW))
                .isInstanceOf(BizException.class).hasMessageContaining("旧密码");
        assertNothingChanged();
    }

    @Test
    void aWrongOldPasswordCountsAsALoginFailure() {
        assertThatThrownBy(() -> service.changePassword(2L, "Wrong@12345", NEW)).isInstanceOf(BizException.class);

        assertThat(cache.<Integer>get(CacheKeyConstant.AUTH_LOGIN_FAIL + "alice")).isEqualTo(1);
        assertThat(cache.getExpire(CacheKeyConstant.AUTH_LOGIN_FAIL + "alice")).isPositive();
    }

    @Test
    void repeatedWrongOldPasswordsLockTheAccountForLoginAndPasswordChange() {
        for (int i = 0; i < properties.getMaxLoginFailCount(); i++) {
            assertThatThrownBy(() -> service.changePassword(2L, "Wrong@12345", NEW)).isInstanceOf(BizException.class);
        }

        assertThatThrownBy(() -> failures.checkLocked("alice"))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(403));
        assertThatThrownBy(() -> service.changePassword(2L, OLD, NEW))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(403));
        assertNothingChanged();
    }

    @Test
    void anAccountLockedByLoginFailuresCannotChangeItsPassword() {
        for (int i = 0; i < properties.getMaxLoginFailCount(); i++) {
            failures.recordFailure("alice");
        }

        assertThatThrownBy(() -> service.changePassword(2L, OLD, NEW))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(403));
        assertNothingChanged();
    }

    @Test
    void rejectsReusingTheOldPassword() {
        assertThatThrownBy(() -> service.changePassword(2L, OLD, OLD))
                .isInstanceOf(BizException.class).hasMessageContaining("不能与旧密码相同");
        assertNothingChanged();
    }

    @Test
    void rejectsAWeakNewPassword() {
        assertThatThrownBy(() -> service.changePassword(2L, OLD, "short"))
                .isInstanceOf(BizException.class).hasMessageContaining("密码长度");
        assertNothingChanged();
        assertThat(validator.validate(request(OLD, "short"))).extracting(v -> v.getPropertyPath().toString())
                .containsExactly("newPassword");
        assertThat(validator.validate(request(OLD, "x".repeat(21)))).isNotEmpty();
        assertThat(validator.validate(request("", NEW))).isNotEmpty();
        assertThat(validator.validate(request(OLD, NEW))).isEmpty();
    }

    @Test
    void successStoresTheNewHashClearsTheFlagAndRevokesSessions() {
        doReturn(true).when(service).updateById(any(SysUser.class));

        service.changePassword(2L, OLD, NEW);

        var captor = ArgumentCaptor.forClass(SysUser.class);
        verify(service).updateById(captor.capture());
        var updated = captor.getValue();
        assertThat(updated.getId()).isEqualTo(2L);
        assertThat(updated.getVersion()).isEqualTo(3L);
        assertThat(updated.getPwdResetRequired()).isZero();
        assertThat(updated.getPassword()).startsWith("{bcrypt}");
        assertThat(encoder.matches(NEW, updated.getPassword())).isTrue();
        verify(publisher).publishEvent(new ForceLogoutEvent(Set.of(2L)));
    }

    @Test
    void controllerChangesTheCurrentUsersPasswordOnTheAllowlistedPath() throws Exception {
        var userService = mock(ISysUserService.class);
        var controller = new SysUserController(userService, mock(ISysRoleService.class), new UserConvert());
        UserContext.setUser(new LoginUser().setUserId(2L).setUsername("alice"));

        controller.changePassword(request(OLD, NEW));

        verify(userService).changePassword(2L, OLD, NEW);
        var method = SysUserController.class.getMethod("changePassword", ChangePasswordRequest.class);
        var base = SysUserController.class.getAnnotation(RequestMapping.class).value()[0];
        assertThat(Arrays.stream(method.getAnnotation(PutMapping.class).value()).map(p -> base + p))
                .containsExactly("/system/user/profile/password");
    }

    private void assertNothingChanged() {
        verify(service, never()).updateById(any(SysUser.class));
        verifyNoInteractions(publisher);
    }

    private static ChangePasswordRequest request(String oldPassword, String newPassword) {
        var request = new ChangePasswordRequest();
        request.setOldPassword(oldPassword);
        request.setNewPassword(newPassword);
        return request;
    }
}
