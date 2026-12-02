package com.alpha.system.dto.request;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RoleRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void createRequestShouldRejectInvalidDataScope() {
        RoleCreateRequest request = new RoleCreateRequest("部门管理员", "dept_admin", null, 99, null, null, null, null);

        assertThat(validator.validate(request))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("dataScope"));
    }

    @Test
    void updateRequestShouldRejectInvalidDataScope() {
        RoleUpdateRequest request = new RoleUpdateRequest(2L, 1L, "部门管理员", "dept_admin", null, 99, null, null, null, null);

        assertThat(validator.validate(request))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("dataScope"));
    }
}
