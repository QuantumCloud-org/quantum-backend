package com.alpha.server;

import com.alpha.framework.exception.GlobalExceptionHandler;
import com.alpha.framework.entity.Result;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 无类级 @Validated 时，@PathVariable 上的 @Size 由 MVC 内置方法校验拦截，并按参数校验失败返回 400。
 */
class PathVariableLimitHandlerTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new IdsController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    void oversizedIdListIsABadRequestWithTheConstraintMessage() throws Exception {
        mvc.perform(delete("/ids/1,2,3"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("单次最多操作 2 条"));
    }

    @Test
    void idListWithinTheLimitPasses() throws Exception {
        mvc.perform(delete("/ids/1,2")).andExpect(status().isOk());
    }

    @RestController
    static class IdsController {
        @DeleteMapping("/ids/{ids}")
        public Result<Void> remove(@PathVariable @Size(max = 2, message = "单次最多操作 2 条") List<Long> ids) {
            return Result.ok();
        }
    }
}
