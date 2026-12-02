package com.alpha.system.controller;

import com.alpha.framework.exception.GlobalExceptionHandler;
import com.alpha.system.convert.DeptConvert;
import com.alpha.system.convert.MenuConvert;
import com.alpha.system.service.ISysDeptService;
import com.alpha.system.service.ISysMenuService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.startsWith;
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
                .andExpect(jsonPath("$.message").value(startsWith("status: ")));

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
                .andExpect(jsonPath("$.message").value(startsWith("visible: ")));

        verifyNoInteractions(service);
    }
}
