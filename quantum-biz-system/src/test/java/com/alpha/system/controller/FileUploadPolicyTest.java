package com.alpha.system.controller;

import com.alpha.security.annotation.RequiresPermission;
import com.alpha.system.dto.response.UploadPolicyVO;
import com.alpha.system.service.ISysFileService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 上传策略读出 file.upload.* 的大小、白名单与禁止名单，权限与上传一致。 */
class FileUploadPolicyTest {

    private final ISysFileService files = mock(ISysFileService.class);

    @Test
    void policyEndpointReturnsSizeAndAllowedExtensions() throws Exception {
        when(files.uploadPolicy()).thenReturn(new UploadPolicyVO(50, List.of("png", "pdf"), List.of("exe")));
        var mvc = MockMvcBuilders.standaloneSetup(new FileController(files)).build();

        mvc.perform(get("/system/file/policy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maxSizeMb").value(50))
                .andExpect(jsonPath("$.data.allowedExtensions[0]").value("png"))
                .andExpect(jsonPath("$.data.allowedExtensions[1]").value("pdf"))
                .andExpect(jsonPath("$.data.forbiddenExtensions[0]").value("exe"));
    }

    @Test
    void policyRequiresUploadPermission() throws NoSuchMethodException {
        var method = FileController.class.getMethod("policy");
        assertThat(method.getAnnotation(GetMapping.class).value()).containsExactly("/policy");
        assertThat(method.getAnnotation(RequiresPermission.class).value()).containsExactly("system:file:upload");
    }

    /** 全局 JacksonConfig 把 long 序列化为字符串，maxSizeMb 用 int 保持数字。 */
    @Test
    void maxSizeIsAnInt() {
        assertThat(UploadPolicyVO.class.getRecordComponents()[0].getType()).isEqualTo(int.class);
    }
}
