package com.alpha.system.service.impl;

import com.alpha.file.config.FileProperties;
import com.alpha.file.entity.FileInfo;
import com.alpha.file.service.FileStorageService;
import com.alpha.file.util.FileUtils;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.system.domain.SysFile;
import com.alpha.system.dto.response.UploadPolicyVO;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static com.alpha.system.domain.table.SysFileTableDef.SYS_FILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SysFileServiceImplTest {
    private static final String SHA256 = "a".repeat(64);
    private final FileStorageService storage = mock(FileStorageService.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final SysFileServiceImpl service = spy(new SysFileServiceImpl(storage, transactions, new FileProperties()));

    @BeforeEach
    void begin() {
        TransactionSynchronizationManager.initSynchronization();
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        doReturn(null).when(service).getOne(any(QueryWrapper.class));
    }

    @AfterEach
    void clear() {
        UserContext.clear();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void uploadPolicyReflectsUploadConfig() {
        var properties = new FileProperties();
        properties.getUpload().setMaxSize(20);
        properties.getUpload().setAllowedExtensions(List.of(" PNG", "jpg", "png", "svg", "tsync"));
        properties.getUpload().setForbiddenExtensions(List.of("SVG", "exe"));

        var policy = new SysFileServiceImpl(storage, transactions, properties).uploadPolicy();

        assertThat(policy.maxSizeMb()).isEqualTo(20);
        assertThat(policy.allowedExtensions()).containsExactly("png", "jpg", "svg", "tsync");
        assertThat(policy.forbiddenExtensions()).containsExactly("svg", "exe");
    }

    @Test
    void defaultUploadPolicyMatchesFilePropertiesDefaults() {
        var policy = service.uploadPolicy();

        assertThat(policy.maxSizeMb()).isEqualTo(50);
        assertThat(policy.allowedExtensions()).startsWith("jpg", "jpeg", "png").contains("pdf", "tsync").doesNotContain("svg", "exe");
        assertThat(policy.forbiddenExtensions()).contains("svg", "exe");
    }

    /** 前后端共用规则：缺扩展名拒绝；在 forbidden 中拒绝；allowed 非空时还须在 allowed 中。 */
    @Test
    void policyDecisionMatchesServerValidationForEveryCase() {
        var cases = Map.of(
                upload(List.of("svg"), List.of("svg")), List.of("a.svg", "a.SVG", "a.png"),
                upload(List.of("PNG"), List.of()), List.of("a.png", "a.PNG", "a.jpg", "noext"),
                upload(List.of(), List.of("exe")), List.of("a.exe", "a.EXE", "a.zip", "noext", "a."),
                upload(List.of(), List.of("gz")), List.of("a.tar.gz", "A.TAR.GZ", "a.tgz"),
                new FileProperties(), List.of("a.jpg", "a.svg", "a.exe", "a.tsync", "a.html", "a.tar.gz", "A.TAR.GZ", "a.Pdf",
                        "a.pdf ", ".pdf", "README", "a."));
        cases.forEach((properties, names) -> {
            var policy = new SysFileServiceImpl(storage, transactions, properties).uploadPolicy();
            for (String name : names) {
                String extension = FileUtils.extensionOf(name);
                boolean serverAccepts = accepts(() -> FileUtils.validateExtension(extension, properties));
                assertThat(policyAccepts(policy, extension)).as(name + " " + policy).isEqualTo(serverAccepts);
            }
        });
        assertThat(accepts(() -> FileUtils.validateExtension("svg", upload(List.of("svg"), List.of("svg"))))).isFalse();
        assertThat(accepts(() -> FileUtils.validateExtension("png", upload(List.of("PNG"), List.of()))))
                .isTrue();
        assertThat(accepts(() -> FileUtils.validateExtension("exe", upload(List.of(), List.of("exe"))))).isFalse();
    }

    private static boolean policyAccepts(UploadPolicyVO policy, String extension) {
        if (extension == null || extension.isBlank()) {
            return false;
        }
        String ext = extension.toLowerCase(Locale.ROOT);
        if (policy.forbiddenExtensions().contains(ext)) {
            return false;
        }
        return policy.allowedExtensions().isEmpty() || policy.allowedExtensions().contains(ext);
    }

    private static boolean accepts(Runnable validation) {
        try {
            validation.run();
            return true;
        } catch (BizException e) {
            return false;
        }
    }

    private static FileProperties upload(List<String> allowed, List<String> forbidden) {
        var properties = new FileProperties();
        properties.getUpload().setAllowedExtensions(allowed);
        properties.getUpload().setForbiddenExtensions(forbidden);
        return properties;
    }

    @Test
    void storesObjectsOutsideTheTransactionThatPersistsTheirMetadata() {
        var service = serviceWithRealTransactions();
        var input = new MockMultipartFile("file", new byte[]{1});
        var storedInTransaction = new AtomicReference<Boolean>();
        var savedInTransaction = new AtomicReference<Boolean>();
        when(storage.upload(input, "files")).thenAnswer(call -> {
            storedInTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
            return stored("files/uploaded");
        });
        doAnswer(call -> {
            savedInTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
            return true;
        }).when(service).save(any(SysFile.class));

        assertThat(service.upload(input, "other", 5L, "files").getFilePath()).isEqualTo("files/uploaded");

        assertThat(storedInTransaction.get()).isFalse();
        assertThat(savedInTransaction.get()).isTrue();
        verify(storage, never()).delete(any());
    }

    @Test
    void uploadRecordsTheUploadersDept() {
        UserContext.setUser(new LoginUser().setUserId(9L).setUsername("alice").setDeptId(10L));
        var input = new MockMultipartFile("file", new byte[]{1});
        when(storage.upload(input, "files")).thenReturn(stored("files/uploaded"));
        doReturn(true).when(service).save(any(SysFile.class));

        assertThat(service.upload(input, "other", 5L, "files").getDeptId()).isEqualTo(10L);
    }

    @Test
    void uploadPersistsTheStoredContentSha256() {
        var input = new MockMultipartFile("file", new byte[]{1});
        when(storage.upload(input, "files")).thenReturn(stored("files/uploaded").setSha256(SHA256));
        doReturn(true).when(service).save(any(SysFile.class));

        assertThat(service.upload(input, "other", 5L, "files").getSha256()).isEqualTo(SHA256);
        assertThat(Arrays.stream(SysFile.class.getDeclaredFields()).map(Field::getName)).doesNotContain("md5");
    }

    @Test
    void deletesTheStoredObjectWhenPersistingMetadataFails() {
        var service = serviceWithRealTransactions();
        var input = new MockMultipartFile("file", new byte[]{1});
        when(storage.upload(input, "files")).thenReturn(stored("files/uploaded"));
        when(storage.delete("files/uploaded")).thenReturn(true);
        doThrow(new IllegalStateException("db down")).when(service).save(any(SysFile.class));

        assertThatThrownBy(() -> service.upload(input, "other", 5L, "files")).hasMessage("db down");

        verify(storage).delete("files/uploaded");
    }

    @Test
    void batchDeletesEveryStoredObjectWhenAnyMetadataRowFails() {
        var service = serviceWithRealTransactions();
        var first = new MockMultipartFile("a", new byte[]{1});
        var second = new MockMultipartFile("b", new byte[]{2});
        when(storage.upload(first, "files")).thenReturn(stored("files/a"));
        when(storage.upload(second, "files")).thenReturn(stored("files/b"));
        doReturn(true).doThrow(new IllegalStateException("db down")).when(service).save(any(SysFile.class));

        assertThatThrownBy(() -> service.uploadBatch(List.of(first, second), "other", 5L, "files"))
                .hasMessage("db down");

        verify(storage).delete("files/a");
        verify(storage).delete("files/b");
    }

    @Test
    void batchDeletesAlreadyStoredObjectsWhenALaterStorageCallFails() {
        var service = serviceWithRealTransactions();
        var first = new MockMultipartFile("a", new byte[]{1});
        var second = new MockMultipartFile("b", new byte[]{2});
        when(storage.upload(first, "files")).thenReturn(stored("files/a"));
        when(storage.upload(second, "files")).thenThrow(new IllegalStateException("storage down"));

        assertThatThrownBy(() -> service.uploadBatch(List.of(first, second), "other", 5L, "files"))
                .hasMessage("storage down");

        verify(storage).delete("files/a");
        verify(service, never()).save(any(SysFile.class));
    }

    @Test
    void deletesTheStoredObjectWhenTheTransactionCannotBegin() {
        TransactionSynchronizationManager.clearSynchronization();
        var service = spy(new SysFileServiceImpl(storage, new NoOpTransactions() {
            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {
                throw new CannotCreateTransactionException("pool exhausted");
            }
        }, new FileProperties()));
        var input = new MockMultipartFile("file", new byte[]{1});
        when(storage.upload(input, "files")).thenReturn(stored("files/uploaded"));
        when(storage.delete("files/uploaded")).thenReturn(true);

        assertThatThrownBy(() -> service.upload(input, "other", 5L, "files"))
                .isInstanceOf(CannotCreateTransactionException.class);

        verify(storage).delete("files/uploaded");
        verify(service, never()).save(any(SysFile.class));
    }

    @Test
    void keepsUploadedObjectWhenCommitOutcomeIsUnknown() {
        uploadFile();

        complete(TransactionSynchronization.STATUS_UNKNOWN);

        verify(storage, never()).delete(any());
    }

    @Test
    void compensatesOnlyAnExplicitUploadRollback() {
        uploadFile();

        complete(TransactionSynchronization.STATUS_ROLLED_BACK);

        verify(storage).delete("files/uploaded");
    }

    @Test
    void survivingMetadataCanDownloadAfterDeletingAnotherRowForTheSamePath() throws IOException {
        var first = file(2L);
        var survivor = file(3L);
        var contents = new AtomicReference<>(new byte[]{1, 2, 3});
        doReturn(List.of(first)).when(service).list(any(QueryWrapper.class));
        doReturn(true).when(service).removeByIds(List.of(2L));
        doReturn(survivor).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).exists(any(QueryWrapper.class));
        when(storage.delete("files/shared")).thenAnswer(invocation -> contents.getAndSet(null) != null);
        when(storage.download("files/shared")).thenAnswer(invocation -> new ByteArrayInputStream(contents.get()));

        assertThat(service.deleteByIds(List.of(2L))).isEqualTo(1);
        verify(service, never()).exists(any(QueryWrapper.class));
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(transactions).getTransaction(argThat(definition -> definition.isReadOnly()
                && definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW));
        verify(service).exists(argThat((QueryWrapper query) ->
                query.from(SYS_FILE).toSQL(DbType.POSTGRE_SQL).contains("\"file_path\" = 'files/shared'")));
        try (var input = service.downloadById(3L)) {
            assertThat(input.readAllBytes()).containsExactly(1, 2, 3);
        }
        verify(storage, never()).delete("files/shared");
    }

    @Test
    void deletesAllMetadataForADuplicatePathAndCleansTheObjectOnceAfterCommit() {
        var first = file(2L);
        var second = file(3L);
        doReturn(List.of(first, second)).when(service).list(any(QueryWrapper.class));
        doReturn(true).when(service).removeByIds(any());
        doReturn(false).when(service).exists(any(QueryWrapper.class));
        when(storage.delete("files/shared")).thenReturn(true);

        assertThat(service.deleteByPath(" files/shared ")).isTrue();
        verify(service).removeByIds(List.of(2L, 3L));
        verify(storage, never()).delete(any());

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(storage).delete("files/shared");
    }

    private void uploadFile() {
        var input = new MockMultipartFile("file", new byte[]{1});
        var uploaded = new FileInfo();
        uploaded.setFilePath("files/uploaded");
        when(storage.upload(input, "files")).thenReturn(uploaded);
        when(storage.delete("files/uploaded")).thenReturn(true);
        doReturn(true).when(service).save(any(SysFile.class));
        service.upload(input, "other", 5L, "files");
    }

    private SysFileServiceImpl serviceWithRealTransactions() {
        TransactionSynchronizationManager.clearSynchronization();
        var service = spy(new SysFileServiceImpl(storage, new NoOpTransactions(), new FileProperties()));
        doReturn(null).when(service).getOne(any(QueryWrapper.class));
        return service;
    }

    private static FileInfo stored(String path) {
        var info = new FileInfo();
        info.setFilePath(path);
        return info;
    }

    /**
     * 不连数据库，但保留 Spring 真实的事务边界与同步回调语义。
     */
    static class NoOpTransactions extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }

    private void complete(int status) {
        TransactionSynchronizationManager.getSynchronizations().forEach(item -> item.afterCompletion(status));
    }

    private static SysFile file(long id) {
        var file = new SysFile();
        file.setId(id);
        file.setFilePath("files/shared");
        return file;
    }
}
