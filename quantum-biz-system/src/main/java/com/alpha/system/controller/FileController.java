package com.alpha.system.controller;

import jakarta.validation.constraints.Size;
import com.alpha.file.util.FileUtils;
import com.alpha.framework.entity.Result;
import com.alpha.logging.annotation.SystemLog;
import com.alpha.logging.enums.BusinessType;
import com.alpha.orm.entity.PageResult;
import com.alpha.security.annotation.RequiresRole;
import com.alpha.security.annotation.RequiresPermission;
import com.alpha.system.domain.SysFile;
import com.alpha.system.dto.request.FileHashQuery;
import com.alpha.system.dto.request.FileInstantRequest;
import com.alpha.system.dto.request.SysFileQuery;
import com.alpha.system.dto.response.UploadPolicyVO;
import com.alpha.system.service.ISysFileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 文件管理控制器
 * <p>
 * 对齐菜单权限 `system:file:*`, 通过 SysFileService 统一落库和生命周期管理。
 */
@Slf4j
@Tag(name = "文件管理")
@RestController
@RequestMapping("/system/file")
@RequiredArgsConstructor
public class FileController {

    private final ISysFileService sysFileService;

    @GetMapping("/list")
    @Operation(summary = "分页查询文件")
    @RequiresPermission("system:file:query")
    public Result<PageResult<SysFile>> list(@Validated SysFileQuery query) {
        return Result.ok(PageResult.of(sysFileService.selectFilePage(query)));
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询文件详情")
    @RequiresPermission("system:file:query")
    public Result<SysFile> getInfo(@PathVariable Long id) {
        return Result.ok(sysFileService.selectById(id));
    }

    @GetMapping("/policy")
    @Operation(summary = "查询上传策略（大小上限与允许的扩展名）")
    @RequiresPermission("system:file:upload")
    public Result<UploadPolicyVO> policy() {
        return Result.ok(sysFileService.uploadPolicy());
    }

    @PostMapping("/upload")
    @Operation(summary = "上传文件")
    @SystemLog(title = "文件管理", businessType = BusinessType.INSERT, saveResult = false)
    @RequiresPermission("system:file:upload")
    public Result<SysFile> upload(@RequestParam("file") MultipartFile file,
                                  @RequestParam(value = "bizType", required = false) String bizType,
                                  @RequestParam(value = "bizId", required = false) Long bizId,
                                  @RequestParam(value = "path", required = false) String path) {
        return Result.ok(sysFileService.upload(file, bizType, bizId, path));
    }

    @PostMapping("/upload/batch")
    @Operation(summary = "批量上传文件")
    @SystemLog(title = "文件管理", businessType = BusinessType.INSERT, saveResult = false)
    @RequiresPermission("system:file:upload")
    public Result<List<SysFile>> uploadBatch(@RequestParam("files") List<MultipartFile> files,
                                             @RequestParam(value = "bizType", required = false) String bizType,
                                             @RequestParam(value = "bizId", required = false) Long bizId,
                                             @RequestParam(value = "path", required = false) String path) {
        return Result.ok(sysFileService.uploadBatch(files, bizType, bizId, path));
    }

    @GetMapping("/check")
    @Operation(summary = "秒传预检（当前用户可见范围内是否已有同内容文件）")
    @RequiresPermission("system:file:upload")
    public Result<Boolean> check(@Validated FileHashQuery query) {
        return Result.ok(sysFileService.existsVisibleCopy(query.getSha256(), query.getSize()));
    }

    @PostMapping("/instant")
    @Operation(summary = "秒传（命中可见同内容文件时登记，不上传内容）")
    @SystemLog(title = "文件管理", businessType = BusinessType.INSERT, saveResult = false)
    @RequiresPermission("system:file:upload")
    public Result<SysFile> instant(@Validated @RequestBody FileInstantRequest request) {
        return Result.ok(sysFileService.instantUpload(request));
    }

    @GetMapping("/download/{id}")
    @Operation(summary = "按 ID 下载文件")
    @RequiresPermission("system:file:download")
    public void downloadById(@PathVariable Long id, HttpServletResponse response) throws IOException {
        SysFile entity = sysFileService.selectById(id);
        streamFile(entity, response, true);
    }

    @GetMapping("/preview/{id}")
    @Operation(summary = "按 ID 预览文件（图片 / PDF 内联）")
    @RequiresPermission("system:file:query")
    public void previewById(@PathVariable Long id, HttpServletResponse response) throws IOException {
        SysFile entity = sysFileService.selectById(id);
        boolean inline = isInlinePreviewable(entity.getExtension());
        streamFile(entity, response, !inline);
    }

    @DeleteMapping("/{ids}")
    @Operation(summary = "批量删除文件")
    @SystemLog(title = "文件管理", businessType = BusinessType.DELETE)
    @RequiresPermission("system:file:remove")
    public Result<Integer> deleteByIds(@PathVariable @Size(max = 500, message = "单次最多操作 500 条") List<Long> ids) {
        return Result.ok(sysFileService.deleteByIds(ids));
    }

    @DeleteMapping("/path")
    @Operation(summary = "按路径删除已登记文件（兼容接口，仅管理员）")
    @SystemLog(title = "文件管理", businessType = BusinessType.DELETE)
    @RequiresRole(com.alpha.framework.constant.CommonConstants.SUPER_ADMIN_ROLE)
    @RequiresPermission("system:file:remove")
    public Result<Boolean> deleteByPath(@RequestParam("path") String path) {
        return Result.ok(sysFileService.deleteByPath(path));
    }

    @GetMapping("/exists")
    @Operation(summary = "检查已登记文件是否存在（按路径，仅管理员）")
    @RequiresRole(com.alpha.framework.constant.CommonConstants.SUPER_ADMIN_ROLE)
    @RequiresPermission("system:file:query")
    public Result<Boolean> exists(@RequestParam("path") String path) {
        return Result.ok(sysFileService.existsByPath(path));
    }

    private void streamFile(SysFile entity, HttpServletResponse response, boolean asAttachment) throws IOException {
        // Content-Type 一律按扩展名推导，不使用上传时客户端自报的 contentType：
        // 否则攻击者可上传魔术字节合法、但 contentType 为 text/html 的多义文件，内联预览时触发存储型 XSS
        String contentType = FileUtils.getMimeType(entity.getExtension());
        response.setContentType(contentType != null ? contentType : MediaType.APPLICATION_OCTET_STREAM_VALUE);
        response.setHeader("X-Content-Type-Options", "nosniff");
        if (entity.getSize() != null && entity.getSize() > 0) {
            response.setContentLengthLong(entity.getSize());
        }

        String encodedName = URLEncoder.encode(entity.getOriginalName(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        String disposition = asAttachment ? "attachment" : "inline";
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                disposition + "; filename*=UTF-8''" + encodedName);

        try (InputStream is = sysFileService.downloadById(entity.getId());
             OutputStream os = response.getOutputStream()) {
            is.transferTo(os);
            os.flush();
        }
    }

    private boolean isInlinePreviewable(String extension) {
        return FileUtils.isImage(extension) || "pdf".equalsIgnoreCase(extension);
    }
}
