package com.alpha.system.dto.response;

import java.util.List;

/**
 * 上传策略：前端预校验用，来源为 file.upload.*，两份名单与后端校验同一规范化（小写、去重、保持配置顺序）。
 * 扩展名提取：取文件名最后一个 '.' 之后的部分，trim 后小写（a.tar.gz → gz，"a.pdf " → pdf）；
 * 无 '.' 或 '.' 在末尾即无扩展名（后端见 FileUtils.extensionOf）。名单条目均为单段扩展名，不含 '.' 与空白（启动时校验）。
 * 共用规则：缺扩展名拒绝；在 forbiddenExtensions 中拒绝；allowedExtensions 非空时还须在其中。
 * maxSizeMb 用 int：全局 JacksonConfig 会把 long 序列化为字符串。
 */
public record UploadPolicyVO(int maxSizeMb, List<String> allowedExtensions, List<String> forbiddenExtensions) {
}
