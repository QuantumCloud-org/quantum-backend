package com.alpha.system.dto.response;

import java.util.List;

/**
 * 上传策略：前端预校验用，来源为 file.upload.*，两份名单与后端校验同一规范化（小写、去重、保持配置顺序）。
 * 共用规则：缺扩展名拒绝；在 forbiddenExtensions 中拒绝；allowedExtensions 非空时还须在其中。
 * maxSizeMb 用 int：全局 JacksonConfig 会把 long 序列化为字符串。
 */
public record UploadPolicyVO(int maxSizeMb, List<String> allowedExtensions, List<String> forbiddenExtensions) {
}
