package com.alpha.file.util;

import com.alpha.file.config.FileProperties;
import com.alpha.framework.exception.BizException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileUtilsTest {

    /** 唯一扩展名规则：取最后一个 '.' 之后的部分，trim 后小写。 */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "a.tar.gz|gz",
            "A.TAR.GZ|gz",
            "'a.pdf '|pdf",
            ".pdf|pdf",
            "report.Pdf|pdf",
            "a.b.c|c",
    })
    void extensionIsTheTrimmedLowerCasedLastSegment(String filename, String expected) {
        assertThat(FileUtils.extensionOf(filename)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"README", "a.", "a. ", "", "dir.v1/README", "dir.v1\\README"})
    void namesWithoutALastSegmentHaveNoExtension(String filename) {
        assertThat(FileUtils.extensionOf(filename)).isEmpty();
    }

    @Test
    void nullNameHasNoExtension() {
        assertThat(FileUtils.extensionOf(null)).isEmpty();
    }

    @Test
    void validateFileJudgesCompoundSuffixByItsLastSegment() {
        var forbidGz = upload(List.of(), List.of("gz"));
        var gzip = new MockMultipartFile("file", "backup.tar.gz", null, new byte[]{0x1f, (byte) 0x8b});
        assertThatThrownBy(() -> FileUtils.validateFile(gzip, forbidGz)).isInstanceOf(BizException.class);

        var allowPdf = upload(List.of("pdf"), List.of());
        var pdf = new MockMultipartFile("file", "Report.PDF ", null, "%PDF-1".getBytes(StandardCharsets.US_ASCII));
        assertThatCode(() -> FileUtils.validateFile(pdf, allowPdf)).doesNotThrowAnyException();

        var noExtension = new MockMultipartFile("file", "README", null, new byte[]{1});
        assertThatThrownBy(() -> FileUtils.validateFile(noExtension, upload(List.of(), List.of())))
                .isInstanceOf(BizException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"tar.gz", " .gz", "p df"})
    void configuredEntriesThatCanNeverMatchFailAtStartup(String entry) {
        var allowed = upload(List.of("png", entry), List.of());
        assertThatThrownBy(allowed::validate).isInstanceOf(IllegalStateException.class).hasMessageContaining(entry.trim());

        var forbidden = upload(List.of(), List.of(entry));
        assertThatThrownBy(forbidden::validate).isInstanceOf(IllegalStateException.class).hasMessageContaining(entry.trim());
    }

    @Test
    void defaultExtensionListsPassStartupValidation() {
        assertThatCode(new FileProperties()::validate).doesNotThrowAnyException();
    }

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
