package com.alpha.system.dto.request;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 密码长度只由 security.password-min-length / password-max-length 在服务层校验，请求 DTO 不再写死长度。
 */
class PasswordLengthPolicyTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void requestDtosLeavePasswordLengthToTheConfiguredServiceCheck() {
        String shortPassword = "abc";
        String longPassword = "x".repeat(30);
        for (String password : List.of(shortPassword, longPassword)) {
            assertThat(validator.validate(new ChangePasswordRequest("old", password))).isEmpty();
            assertThat(validator.validate(new ResetPasswordRequest(1L, 1L, password))).isEmpty();
            assertThat(validator.validateProperty(new UserCreateRequest("alice", password, "A", null, null, null, null, null,
                    null, null), "password")).isEmpty();
        }
    }

    @Test
    void passwordsAreStillRequired() {
        assertThat(validator.validate(new ChangePasswordRequest("old", " "))).isNotEmpty();
        assertThat(validator.validate(new ResetPasswordRequest(1L, 1L, ""))).isNotEmpty();
    }
}
