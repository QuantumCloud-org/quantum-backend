package com.alpha.system.controller;

import com.alpha.framework.exception.GlobalExceptionHandler;
import com.alpha.system.convert.DeptConvert;
import com.alpha.system.convert.MenuConvert;
import com.alpha.system.service.ISysDeptService;
import com.alpha.system.service.ISysMenuService;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * record 查询对象走构造器绑定：查询参数类型不匹配须是 400 + 统一 Result 结构，而非 500。
 */
class RecordQueryBindingTest {

    @Test
    void typeMismatchOnDeptQueryIsABadRequest() throws Exception {
        var service = mock(ISysDeptService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SysDeptController(service, new DeptConvert()))
                .setControllerAdvice(new GlobalExceptionHandler()).build();

        mvc.perform(get("/system/dept/list").param("status", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("status: 参数格式不正确"))
                .andExpect(jsonPath("$.message").value(not(containsString("java."))));

        verifyNoInteractions(service);
    }

    @Test
    void typeMismatchOnMenuQueryIsABadRequest() throws Exception {
        var service = mock(ISysMenuService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SysMenuController(service, new MenuConvert()))
                .setControllerAdvice(new GlobalExceptionHandler()).build();

        mvc.perform(get("/system/menu/list").param("visible", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("visible: 参数格式不正确"));

        verifyNoInteractions(service);
    }

    @Test
    void typeMismatchOnAPathVariableHidesTheJavaType() throws Exception {
        var service = mock(ISysDeptService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SysDeptController(service, new DeptConvert()))
                .setControllerAdvice(new GlobalExceptionHandler()).build();

        mvc.perform(get("/system/dept/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("deptId: 参数格式不正确"));
    }

    @Test
    void validationMessagesStayAsDeclaredNextToAMismatch() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler()).build();

        mvc.perform(get("/probe").param("name", "toolong").param("size", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("name: 名称过长")))
                .andExpect(jsonPath("$.message").value(containsString("size: 参数格式不正确")))
                .andExpect(jsonPath("$.message").value(not(containsString("java."))));
    }

    record ProbeQuery(@Size(max = 3, message = "名称过长") String name, Integer size) {
    }

    @RestController
    static class ProbeController {

        @GetMapping("/probe")
        String probe(@Validated ProbeQuery query) {
            return "ok";
        }
    }
}
