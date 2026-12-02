package com.alpha.file.config;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 文件存储配置属性
 */
@Data
@Component
@ConfigurationProperties(prefix = "file")
public class FileProperties {

    /**
     * 存储类型：local / rustfs
     */
    private String storageType = "local";

    /**
     * 本地存储配置
     */
    private Local local = new Local();

    /**
     * RustFS（S3 兼容）配置
     */
    private Rustfs rustfs = new Rustfs();

    /**
     * 上传配置
     */
    private Upload upload = new Upload();

    @PostConstruct
    public void validate() {
        if ("rustfs".equalsIgnoreCase(storageType)) {
            if (rustfs.getAccessKey() == null || rustfs.getAccessKey().isBlank()) {
                throw new IllegalStateException("file.rustfs.access-key 未配置");
            }
            if (rustfs.getSecretKey() == null || rustfs.getSecretKey().isBlank()) {
                throw new IllegalStateException("file.rustfs.secret-key 未配置");
            }
        }
        upload.validateExtensions();
    }

    @Data
    public static class Local {
        /**
         * 存储路径
         */
        private String basePath = "/data/files";

        /**
         * 访问域名
         */
        private String domain = "http://localhost:8080/api/file";
    }

    @Data
    public static class Rustfs {
        /**
         * 服务地址
         */
        private String endpoint = "http://localhost:9000";

        /**
         * Access Key
         */
        private String accessKey;

        /**
         * Secret Key
         */
        private String secretKey;

        /**
         * 默认 Bucket
         */
        private String bucket = "quantum";

        /**
         * 区域
         */
        private String region = "cn-north-1";

        /**
         * 是否使用路径样式访问（true: path-style, false: virtual-hosted-style）
         */
        private boolean pathStyleAccess = true;

        /**
         * 单次 S3 调用总超时（含重试）
         */
        private Duration apiCallTimeout = Duration.ofMinutes(2);

        /**
         * 单次尝试超时
         */
        private Duration apiCallAttemptTimeout = Duration.ofSeconds(45);
    }

    @Data
    public static class Upload {
        /**
         * 最大文件大小（MB）
         */
        private int maxSize = 50;

        /**
         * 允许的文件扩展名
         */
        private List<String> allowedExtensions = Arrays.asList(
                // 图片
                "jpg", "jpeg", "png", "gif", "bmp", "webp", "ico",
                // 文档
                "doc", "docx", "xls", "xlsx", "ppt", "pptx", "pdf", "txt", "md",
                // 压缩包
                "zip", "rar", "7z", "tar", "gz",
                // 业务文件
                "tsync",
                // 视频
                "mp4", "avi", "mov", "wmv", "flv", "mkv",
                // 音频
                "mp3", "wav", "flac", "aac"
        );

        /**
         * 禁止的文件扩展名
         */
        private List<String> forbiddenExtensions = Arrays.asList(
                "exe", "bat", "cmd", "sh", "php", "jsp", "asp", "aspx", "dll", "so", "svg"
        );

        /**
         * 规范化后的白名单（trim、小写、去空、去重、保持配置顺序），上传校验与上传策略共用
         */
        public List<String> normalizedAllowed() {
            return normalize(allowedExtensions);
        }

        /**
         * 规范化后的禁止名单（规则同 {@link #normalizedAllowed()}）
         */
        public List<String> normalizedForbidden() {
            return normalize(forbiddenExtensions);
        }

        /**
         * 名单条目须是单段扩展名：上传扩展名只取文件名最后一个 '.' 之后的部分，含 '.' 或空白的条目（如 tar.gz）永远匹配不到
         */
        void validateExtensions() {
            requireSingleSegment("file.upload.allowed-extensions", normalizedAllowed());
            requireSingleSegment("file.upload.forbidden-extensions", normalizedForbidden());
        }

        private static void requireSingleSegment(String property, List<String> extensions) {
            for (String extension : extensions) {
                if (extension.contains(".") || extension.chars().anyMatch(Character::isWhitespace)) {
                    throw new IllegalStateException(property + " 含无法匹配的扩展名「" + extension
                            + "」：扩展名按文件名最后一个 '.' 之后的单段匹配，不能含 '.' 或空白");
                }
            }
        }

        private static List<String> normalize(List<String> extensions) {
            if (extensions == null) {
                return List.of();
            }
            return extensions.stream()
                    .filter(Objects::nonNull)
                    .map(ext -> ext.trim().toLowerCase(Locale.ROOT))
                    .filter(ext -> !ext.isEmpty())
                    .distinct()
                    .toList();
        }
    }
}
