package com.alpha.system.dto.request;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.core.ResolvableType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.ServletRequestDataBinder;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class RequestRecordContractTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void requestDtosShouldBeRecords() {
        List<Class<?>> types = List.of(
                ChangePasswordRequest.class, DeptCreateRequest.class, DeptQuery.class, DeptUpdateRequest.class,
                DictDataCreateRequest.class, DictDataUpdateRequest.class, DictTypeCreateRequest.class,
                DictTypeUpdateRequest.class, FileHashQuery.class, FileInstantRequest.class, LoginRequest.class,
                MenuCreateRequest.class, MenuQuery.class, MenuUpdateRequest.class, ProfileUpdateRequest.class,
                ResetPasswordRequest.class, RoleCreateRequest.class, RoleUpdateRequest.class, UserCreateRequest.class,
                UserImportRequest.class, UserStatusUpdateRequest.class, UserUpdateRequest.class);

        assertThat(types).allSatisfy(type -> assertThat(type.isRecord()).as(type.getSimpleName()).isTrue());
    }

    @Test
    void jsonBindingShouldTrimUserFields() {
        var request = mapper.readValue("""
                {"username":" alice ","password":" Passw0rd! ","nickname":" A ","phone":" 13800000000 ",
                 "email":" a@b.cn ","sex":1,"deptId":1,"status":1,"roleIds":[2],"remark":" r "}
                """, UserCreateRequest.class);

        assertThat(request.username()).isEqualTo("alice");
        assertThat(request.password()).isEqualTo("Passw0rd!");
        assertThat(request.nickname()).isEqualTo("A");
        assertThat(request.phone()).isEqualTo("13800000000");
        assertThat(request.email()).isEqualTo("a@b.cn");
        assertThat(request.remark()).isEqualTo("r");
        assertThat(request.roleIds()).containsExactly(2L);
        assertThat(validator.validate(request)).isEmpty();
        // 操作日志按属性名脱敏：record 序列化后属性名须与原 JavaBean 一致
        assertThat(mapper.valueToTree(request).propertyNames()).contains("username", "password", "roleIds");
    }

    @Test
    void jsonBindingShouldTrimProfileOptionalFieldsToNull() {
        var request = mapper.readValue("""
                {"version":1,"nickname":" Bob ","email":"  ","phone":" ","sex":0,"remark":" "}
                """, ProfileUpdateRequest.class);

        assertThat(request.nickname()).isEqualTo("Bob");
        assertThat(request.email()).isNull();
        assertThat(request.phone()).isNull();
        assertThat(request.remark()).isNull();
        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void loginRememberMeShouldDefaultToFalse() {
        var request = mapper.readValue("""
                {"username":"admin","password":"secret"}
                """, LoginRequest.class);

        assertThat(request.rememberMe()).isFalse();
    }

    @Test
    void updateRequestShouldCarryInheritedFieldsAndValidateEachConstraintOnce() {
        var request = mapper.readValue("""
                {"id":1,"version":2,"dictType":"sys_x","dictLabel":"","dictValue":"1","isDefault":"Y","status":1}
                """, DictDataUpdateRequest.class);

        assertThat(request.isDefault()).isEqualTo("Y");
        Set<ConstraintViolation<DictDataUpdateRequest>> violations = validator.validate(request);
        assertThat(violations).singleElement()
                .satisfies(violation -> assertThat(violation.getPropertyPath().toString()).isEqualTo("dictLabel"));
    }

    @Test
    void queryRecordShouldBindFromRequestParameters() {
        var servletRequest = new MockHttpServletRequest();
        servletRequest.addParameter("sha256", "a".repeat(64));
        servletRequest.addParameter("size", "12");
        var binder = new ServletRequestDataBinder(null, "query");
        binder.setTargetType(ResolvableType.forClass(FileHashQuery.class));

        binder.construct(servletRequest);

        var query = (FileHashQuery) binder.getTarget();
        assertThat(query.sha256()).isEqualTo("a".repeat(64));
        assertThat(query.size()).isEqualTo(12L);
        assertThat(validator.validate(query)).isEmpty();
    }
}
