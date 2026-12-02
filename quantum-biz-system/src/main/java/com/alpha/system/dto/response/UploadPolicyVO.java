package com.alpha.system.dto.response;

import java.util.List;

/**
 * 上传策略：前端预校验用，来源为 file.upload.*（不含禁止扩展名）。
 * maxSizeMb 用 int：全局 JacksonConfig 会把 long 序列化为字符串。
 */
public record UploadPolicyVO(int maxSizeMb, List<String> allowedExtensions) {
}
