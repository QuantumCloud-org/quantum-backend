package com.alpha.file.util;

import com.alpha.file.config.FileProperties;
import com.alpha.framework.exception.BizException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileUtilsTest {

    @Test
    void forbiddenWinsEvenWhenAlsoAllowed() {
        var properties = upload(List.of("svg"), List.of("svg"));
        assertThatThrownBy(() -> FileUtils.validateExtension("svg", properties)).isInstanceOf(BizException.class);
    }

    @Test
    void allowedEntriesAreNormalizedBeforeMatching() {
        var properties = upload(List.of(" PNG "), List.of());
        assertThatCode(() -> FileUtils.validateExtension("png", properties)).doesNotThrowAnyException();
        assertThatCode(() -> FileUtils.validateExtension("PNG", properties)).doesNotThrowAnyException();
    }

    @Test
    void emptyAllowlistStillRejectsForbidden() {
        var properties = upload(List.of(), List.of("EXE"));
        assertThatThrownBy(() -> FileUtils.validateExtension("exe", properties)).isInstanceOf(BizException.class);
        assertThatCode(() -> FileUtils.validateExtension("anything", properties)).doesNotThrowAnyException();
    }

    @Test
    void normalizedListsTrimLowerCaseAndDeDupeInOrder() {
        var upload = upload(List.of(" PNG", "jpg", "png", "", "Jpg"), List.of("EXE", " exe")).getUpload();
        assertThat(upload.normalizedAllowed()).containsExactly("png", "jpg");
        assertThat(upload.normalizedForbidden()).containsExactly("exe");
    }

    private static FileProperties upload(List<String> allowed, List<String> forbidden) {
        var properties = new FileProperties();
        properties.getUpload().setAllowedExtensions(allowed);
        properties.getUpload().setForbiddenExtensions(forbidden);
        return properties;
    }

    @Test
    void validatesMagicBytesWhenTheUploadStreamReadsInChunks() {
        byte[] content = "%PDF-example".getBytes(StandardCharsets.US_ASCII);
        var file = new MockMultipartFile("file", "report.pdf", "application/pdf", content) {
            @Override
            public InputStream getInputStream() {
                var source = new ByteArrayInputStream(content);
                return new InputStream() {
                    @Override
                    public int read() {
                        return source.read();
                    }

                    @Override
                    public int read(byte[] bytes, int offset, int length) {
                        return source.read(bytes, offset, Math.min(length, 2));
                    }
                };
            }
        };

        assertThatCode(() -> FileUtils.validateMagicBytes(file, "pdf")).doesNotThrowAnyException();
    }

    @Test
    void validateObjectKeyPartsShouldAllowNormalRelativeKey() {
        assertThatCode(() -> FileUtils.validateObjectKeyParts("biz/reports", "safe.pdf"))
                .doesNotThrowAnyException();
    }

    @Test
    void validateObjectKeyPartsShouldRejectTraversalPath() {
        assertThatThrownBy(() -> FileUtils.validateObjectKeyParts("../admin", "safe.pdf"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("非法文件路径");
    }

    @Test
    void validateObjectKeyPartsShouldRejectFileNameWithSeparators() {
        assertThatThrownBy(() -> FileUtils.validateObjectKeyParts("biz/reports", "../evil.pdf"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("非法文件名");

        assertThatThrownBy(() -> FileUtils.validateObjectKeyParts("biz/reports", "nested/evil.pdf"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("非法文件名");
    }
}
