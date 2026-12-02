package com.alpha.file.service.impl;

import com.alpha.file.config.FileProperties;
import com.alpha.file.entity.FileInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 存储层在写入时流式计算内容 SHA-256（小写 hex），作为去重键。
 */
class FileStorageServiceDigestTest {

    private static final byte[] PDF_HEADER = "%PDF-example".getBytes(StandardCharsets.US_ASCII);

    @Test
    void localUploadRecordsTheContentSha256(@TempDir Path directory) throws Exception {
        var properties = new FileProperties();
        properties.getLocal().setBasePath(directory.toString());
        var storage = new LocalFileStorageServiceImpl(properties);
        var upload = new MockMultipartFile("file", "report.pdf", "application/pdf", PDF_HEADER);

        assertThat(storage.upload(upload, "reports").getSha256()).isEqualTo(sha256(PDF_HEADER));
    }

    @Test
    void storedExtensionStorageNameAndContentTypeUseTheLastSegment(@TempDir Path directory) {
        var properties = new FileProperties();
        properties.getLocal().setBasePath(directory.toString());
        var storage = new LocalFileStorageServiceImpl(properties);
        var upload = new MockMultipartFile("file", "Report.Final.PDF ", "application/pdf", PDF_HEADER);

        FileInfo info = storage.upload(upload, "reports");

        assertThat(info.getExtension()).isEqualTo("pdf");
        assertThat(info.getStorageName()).matches("[0-9a-f]{32}\\.pdf");
        assertThat(info.getContentType()).isEqualTo("application/pdf");
    }

    @Test
    void s3UploadRecordsTheSha256OfTheStreamItSent() throws Exception {
        var storage = new RustfsFileStorageServiceImpl(new FileProperties());
        var client = mock(S3Client.class);
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenAnswer(call -> {
            RequestBody body = call.getArgument(1);
            try (var stream = body.contentStreamProvider().newStream()) {
                assertThat(stream.readAllBytes()).isEqualTo(PDF_HEADER);
            }
            return PutObjectResponse.builder().build();
        });
        ReflectionTestUtils.setField(storage, "s3Client", client);
        var upload = new MockMultipartFile("file", "report.pdf", "application/pdf", PDF_HEADER);

        assertThat(storage.upload(upload, "reports").getSha256()).isEqualTo(sha256(PDF_HEADER));
    }

    @Test
    void fileInfoCarriesNoMd5() {
        assertThat(Arrays.stream(FileInfo.class.getDeclaredFields()).map(Field::getName)).doesNotContain("md5");
    }

    private static String sha256(byte[] content) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }
}
