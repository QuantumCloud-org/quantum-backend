package com.alpha.system.service.impl;

import com.alpha.file.config.FileProperties;
import com.alpha.file.entity.FileInfo;
import com.alpha.file.service.FileStorageService;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.logging.annotation.SystemLog;
import com.alpha.logging.enums.BusinessType;
import com.alpha.orm.aspect.DataScopeAspect;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.security.annotation.RequiresPermission;
import com.alpha.system.controller.FileController;
import com.alpha.system.domain.SysFile;
import com.alpha.system.dto.request.FileHashQuery;
import com.alpha.system.dto.request.FileInstantRequest;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.query.QueryWrapper;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.stubbing.Answer;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Supplier;

import static com.alpha.system.domain.table.SysFileTableDef.SYS_FILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 同内容（SHA-256 + size）只存一份：上传判重、引用计数删除、秒传。
 */
class SysFileDedupeTest {

    private static final String SHA256 = "ab".repeat(32);

    private final FileStorageService storage = mock(FileStorageService.class);
    private final SysFileServiceImpl service = spy(new SysFileServiceImpl(storage, new SysFileServiceImplTest.NoOpTransactions(), new FileProperties()));
    private final MockMultipartFile input = new MockMultipartFile("file", "b.png", "image/png", new byte[]{1, 2, 3});

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    void sameContentForTheSameBizFromAnotherUserAddsARowOwnedByTheUploader() {
        UserContext.setUser(deptManager());
        var existing = row(7L, "attachment", 5L);
        existing.setUploadBy(5L);
        existing.setDeptId(20L);
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(existing).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).save(any(SysFile.class));

        SysFile saved = service.upload(input, "attachment", 5L, "files");

        assertThat(saved).isNotSameAs(existing);
        assertThat(saved.getUploadBy()).isEqualTo(9L);
        assertThat(saved.getDeptId()).isEqualTo(10L);
        assertThat(saved.getOriginalName()).isEqualTo("b.png");
        assertThat(saved.getFilePath()).isEqualTo("files/shared");
        verify(storage).delete("files/fresh");
        verify(storage, never()).delete("files/shared");
    }

    @Test
    void sameContentForAnotherBizAddsARowOnTheExistingObject() {
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(row(7L, "avatar", 1L)).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).save(any(SysFile.class));

        SysFile saved = service.upload(input, "attachment", 5L, "files");

        assertThat(saved.getFilePath()).isEqualTo("files/shared");
        assertThat(saved.getStorageName()).isEqualTo("shared.png");
        assertThat(saved.getUrl()).isEqualTo("http://files/shared");
        assertThat(saved.getBucket()).isEqualTo("bucket");
        assertThat(saved.getStorageType()).isEqualTo("rustfs");
        assertThat(saved.getOriginalName()).isEqualTo("b.png");
        assertThat(saved.getSha256()).isEqualTo(SHA256);
        assertThat(saved.getBizType()).isEqualTo("attachment");
        assertThat(saved.getBizId()).isEqualTo(5L);
        verify(storage).delete("files/fresh");
        verify(storage, never()).delete("files/shared");
    }

    @Test
    void newContentKeepsItsOwnObject() {
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(null).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).save(any(SysFile.class));

        assertThat(service.upload(input, "attachment", 5L, "files").getFilePath()).isEqualTo("files/fresh");

        verify(storage, never()).delete(any());
    }

    @Test
    void looksUpLiveCopiesBySha256AndSizeAcrossBiz() {
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(null).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).save(any(SysFile.class));

        service.upload(input, "attachment", 5L, "files");

        var queries = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service, times(1)).getOne(queries.capture());
        assertThat(sql(queries.getValue()))
                .contains("\"sha256\" = '" + SHA256 + "'")
                .contains("\"size\" = 3")
                .doesNotContain("biz_");
    }

    @Test
    void localBackendOnlyReusesCopiesStoredLocally() {
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(null).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).save(any(SysFile.class));

        service.upload(input, "attachment", 5L, "files");

        var queries = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service, times(1)).getOne(queries.capture());
        assertThat(queries.getAllValues()).allSatisfy(query -> assertThat(sql(query))
                .contains("\"storage_type\" = 'local'")
                .doesNotContain("bucket"));
    }

    @Test
    void rustfsBackendOnlyReusesCopiesInTheSameBucket() {
        var properties = new FileProperties();
        properties.setStorageType("rustfs");
        properties.getRustfs().setBucket("archive");
        var rustfs = spy(new SysFileServiceImpl(storage, new SysFileServiceImplTest.NoOpTransactions(), properties));
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(null).when(rustfs).getOne(any(QueryWrapper.class));
        doReturn(true).when(rustfs).save(any(SysFile.class));

        rustfs.upload(input, "attachment", 5L, "files");

        var queries = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(rustfs, times(1)).getOne(queries.capture());
        assertThat(queries.getAllValues()).allSatisfy(query -> assertThat(sql(query))
                .contains("\"storage_type\" = 'rustfs'")
                .contains("\"bucket\" = 'archive'"));
    }

    @Test
    void checkAndInstantOnlyHitCopiesOnTheCurrentBackend() {
        UserContext.setUser(deptManager());
        var queries = ArgumentCaptor.forClass(QueryWrapper.class);
        doReturn(false).when(service).exists(queries.capture());
        doReturn(null).when(service).getOne(queries.capture());

        scoped(service).existsVisibleCopy(SHA256, 3L);
        assertThatThrownBy(() -> scoped(service).instantUpload(instant("attachment", 5L))).isInstanceOf(BizException.class);

        assertThat(queries.getAllValues()).hasSize(2).allSatisfy(query -> assertThat(sql(query))
                .contains("\"storage_type\" = 'local'"));
    }

    @Test
    void uploadLocksTheLiveCopyItReuses() {
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(null).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).save(any(SysFile.class));

        service.upload(input, "attachment", 5L, "files");

        var queries = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service, times(1)).getOne(queries.capture());
        assertThat(queries.getAllValues()).allSatisfy(query -> assertThat(sql(query)).endsWith("FOR UPDATE"));
    }

    @Test
    void instantUploadLocksTheLiveCopyItReusesInsideATransaction() throws NoSuchMethodException {
        UserContext.setUser(deptManager());
        doReturn(null).when(service).getOne(any(QueryWrapper.class));

        assertThatThrownBy(() -> scoped(service).instantUpload(instant("attachment", 5L))).isInstanceOf(BizException.class);

        var queries = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service, times(1)).getOne(queries.capture());
        assertThat(queries.getAllValues()).allSatisfy(query -> assertThat(sql(query))
                .contains("\"sys_file\".\"dept_id\" IN (10, 11)")
                .endsWith("FOR UPDATE"));
        assertThat(SysFileServiceImpl.class.getMethod("instantUpload", FileInstantRequest.class)
                .getAnnotation(Transactional.class)).isNotNull();
    }

    @Test
    void failedRowOnASharedObjectRemovesOnlyTheNewObject() {
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(row(7L, "avatar", 1L)).when(service).getOne(any(QueryWrapper.class));
        doThrow(new IllegalStateException("db down")).when(service).save(any(SysFile.class));

        assertThatThrownBy(() -> service.upload(input, "attachment", 5L, "files")).hasMessage("db down");

        verify(storage).delete("files/fresh");
        verify(storage, never()).delete("files/shared");
    }

    @Test
    void deletingARowWhoseObjectIsStillReferencedKeepsTheObject() {
        doReturn(List.of(row(7L, "avatar", 1L))).when(service).list(any(QueryWrapper.class));
        doReturn(true).when(service).removeByIds(List.of(7L));
        doReturn(true).when(service).exists(any(QueryWrapper.class));

        assertThat(inTransaction(() -> service.deleteByIds(List.of(7L)))).isEqualTo(1);

        verify(service).exists(any(QueryWrapper.class));
        verify(storage, never()).delete(any());
    }

    @Test
    void deletingTheLastReferenceRemovesTheObjectOnlyAfterCommit() {
        doReturn(List.of(row(7L, "avatar", 1L))).when(service).list(any(QueryWrapper.class));
        doReturn(true).when(service).removeByIds(List.of(7L));
        doReturn(false).when(service).exists(any(QueryWrapper.class));
        when(storage.delete("files/shared")).thenReturn(true);

        inTransaction(() -> {
            service.deleteByIds(List.of(7L));
            verify(storage, never()).delete(any());
            return null;
        });

        verify(storage).delete("files/shared");
    }

    @Test
    void deleteByPathKeepsAnObjectStillReferencedByAnotherLiveRow() {
        doReturn(List.of(row(7L, "avatar", 1L))).when(service).list(any(QueryWrapper.class));
        doReturn(true).when(service).removeByIds(List.of(7L));
        doReturn(true).when(service).exists(any(QueryWrapper.class));

        assertThat(inTransaction(() -> service.deleteByPath("files/shared"))).isTrue();

        verify(storage, never()).delete(any());
    }

    @Test
    void deleteByPathRemovesAnUnreferencedObjectOnlyAfterCommit() {
        doReturn(List.of(row(7L, "avatar", 1L))).when(service).list(any(QueryWrapper.class));
        doReturn(true).when(service).removeByIds(List.of(7L));
        doReturn(false).when(service).exists(any(QueryWrapper.class));
        when(storage.delete("files/shared")).thenReturn(true);

        inTransaction(() -> {
            service.deleteByPath("files/shared");
            verify(storage, never()).delete(any());
            return null;
        });

        verify(storage).delete("files/shared");
    }

    @Test
    void rolledBackDeleteKeepsTheObject() {
        doReturn(List.of(row(7L, "avatar", 1L))).when(service).list(any(QueryWrapper.class));
        doReturn(true).when(service).removeByIds(List.of(7L));
        doReturn(false).when(service).exists(any(QueryWrapper.class));

        assertThatThrownBy(() -> inTransaction(() -> {
            service.deleteByIds(List.of(7L));
            throw new IllegalStateException("later step failed");
        })).hasMessage("later step failed");

        verify(storage, never()).delete(any());
    }

    @Test
    void checkMissesAFileOutsideTheUsersDataScope() {
        UserContext.setUser(deptManager());
        doAnswer(onlyUnscoped(true, false)).when(service).exists(any(QueryWrapper.class));

        assertThat(scoped(service).existsVisibleCopy(SHA256, 3L)).isFalse();

        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service).exists(query.capture());
        assertThat(sql(query.getValue()))
                .contains("\"sha256\" = '" + SHA256 + "'")
                .contains("\"size\" = 3")
                .contains("\"sys_file\".\"dept_id\" IN (10, 11)");
    }

    @Test
    void checkHitsAFileInsideTheUsersDataScope() {
        UserContext.setUser(deptManager());
        doAnswer(onlyUnscoped(false, true)).when(service).exists(any(QueryWrapper.class));

        assertThat(scoped(service).existsVisibleCopy(SHA256, 3L)).isTrue();
    }

    @Test
    void checkWithoutTheDataScopeAspectFailsClosed() {
        UserContext.setUser(deptManager());
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        doReturn(false).when(service).exists(query.capture());

        service.existsVisibleCopy(SHA256, 3L);

        assertThat(sql(query.getValue())).contains("1 = 0");
    }

    @Test
    void instantUploadOfAnInvisibleFileIsNotFound() {
        UserContext.setUser(deptManager());
        doAnswer(onlyUnscoped(row(7L, "avatar", 1L), null)).when(service).getOne(any(QueryWrapper.class));

        assertThatThrownBy(() -> scoped(service).instantUpload(instant("attachment", 5L)))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));

        verify(service, never()).save(any(SysFile.class));
    }

    @Test
    void instantUploadOfAVisibleFileAddsARowOnTheExistingObject() {
        UserContext.setUser(deptManager());
        doAnswer(onlyUnscoped(null, row(7L, "avatar", 1L))).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).save(any(SysFile.class));

        SysFile saved = scoped(service).instantUpload(instant("attachment", 5L));

        assertThat(saved.getFilePath()).isEqualTo("files/shared");
        assertThat(saved.getStorageName()).isEqualTo("shared.png");
        assertThat(saved.getUrl()).isEqualTo("http://files/shared");
        assertThat(saved.getExtension()).isEqualTo("png");
        assertThat(saved.getSha256()).isEqualTo(SHA256);
        assertThat(saved.getSize()).isEqualTo(3L);
        assertThat(saved.getOriginalName()).isEqualTo("c.png");
        assertThat(saved.getBizType()).isEqualTo("attachment");
        assertThat(saved.getBizId()).isEqualTo(5L);
        assertThat(saved.getDeptId()).isEqualTo(10L);
        verify(storage, never()).upload(any(), any());
        verify(storage, never()).delete(any());
    }

    @Test
    void instantUploadForTheSameBizAddsARowOwnedByTheCaller() {
        UserContext.setUser(deptManager());
        var existing = row(7L, "attachment", 5L);
        existing.setUploadBy(5L);
        existing.setDeptId(11L);
        doAnswer(onlyUnscoped(null, existing)).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).save(any(SysFile.class));

        SysFile saved = scoped(service).instantUpload(instant("attachment", 5L));

        assertThat(saved).isNotSameAs(existing);
        assertThat(saved.getUploadBy()).isEqualTo(9L);
        assertThat(saved.getDeptId()).isEqualTo(10L);
        assertThat(saved.getOriginalName()).isEqualTo("c.png");
        assertThat(saved.getFilePath()).isEqualTo("files/shared");
    }

    @ParameterizedTest
    @ValueSource(strings = {"invoice.html", "invoice.jpg", "invoice", "invoice.png.exe"})
    void instantUploadRejectsANameWhoseExtensionDiffersFromTheCopy(String originalName) {
        UserContext.setUser(deptManager());
        doAnswer(onlyUnscoped(null, row(7L, "avatar", 1L))).when(service).getOne(any(QueryWrapper.class));
        var request = instant("attachment", 5L, originalName);

        assertThatThrownBy(() -> scoped(service).instantUpload(request))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400));

        verify(service, never()).save(any(SysFile.class));
    }

    @Test
    void instantUploadRejectsAnExtensionOutsideTheUploadWhitelist() {
        UserContext.setUser(deptManager());
        var copy = row(7L, "avatar", 1L);
        copy.setExtension("svg");
        doAnswer(onlyUnscoped(null, copy)).when(service).getOne(any(QueryWrapper.class));
        var request = instant("attachment", 5L, "logo.svg");

        assertThatThrownBy(() -> scoped(service).instantUpload(request))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400));

        verify(service, never()).save(any(SysFile.class));
    }

    @Test
    void instantUploadMatchesTheExtensionIgnoringCase() {
        UserContext.setUser(deptManager());
        doAnswer(onlyUnscoped(null, row(7L, "avatar", 1L))).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).save(any(SysFile.class));
        var request = instant("attachment", 5L, "C.PNG");

        assertThat(scoped(service).instantUpload(request).getOriginalName()).isEqualTo("C.PNG");
    }

    @ParameterizedTest
    @ValueSource(strings = {"backup.tar.gz", "BACKUP.TAR.GZ", "backup.gz "})
    void instantUploadJudgesTheExtensionByTheTrimmedLastSegment(String originalName) {
        UserContext.setUser(deptManager());
        var copy = row(7L, "avatar", 1L);
        copy.setExtension("gz");
        doAnswer(onlyUnscoped(null, copy)).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).save(any(SysFile.class));
        var request = instant("attachment", 5L, originalName);

        assertThat(scoped(service).instantUpload(request).getExtension()).isEqualTo("gz");
    }

    @Test
    void hashQueryAcceptsOnlyLowercaseSha256AndAPositiveSize() {
        var validator = Validation.buildDefaultValidatorFactory().getValidator();

        assertThat(validator.validate(hash(SHA256, 3L))).isEmpty();
        assertThat(validator.validate(hash(SHA256.toUpperCase(), 3L))).isNotEmpty();
        assertThat(validator.validate(hash(SHA256.substring(1), 3L))).isNotEmpty();
        assertThat(validator.validate(hash("g".repeat(64), 3L))).isNotEmpty();
        assertThat(validator.validate(hash(null, 3L))).isNotEmpty();
        assertThat(validator.validate(hash(SHA256, 0L))).isNotEmpty();
        assertThat(validator.validate(hash(SHA256, null))).isNotEmpty();
        assertThat(validator.validate(new FileInstantRequest(SHA256, -1L, "c.png", "attachment", 5L))).isNotEmpty();
        assertThat(validator.validate(instant("attachment", 5L, " "))).isNotEmpty();
    }

    @Test
    void checkAndInstantRequireTheUploadPermissionAndInstantIsAudited() throws NoSuchMethodException {
        Method check = FileController.class.getMethod("check", FileHashQuery.class);
        Method instant = FileController.class.getMethod("instant", FileInstantRequest.class);

        assertThat(check.getAnnotation(GetMapping.class).value()).containsExactly("/check");
        assertThat(check.getAnnotation(RequiresPermission.class).value()).containsExactly("system:file:upload");
        assertThat(instant.getAnnotation(PostMapping.class).value()).containsExactly("/instant");
        assertThat(instant.getAnnotation(RequiresPermission.class).value()).containsExactly("system:file:upload");
        assertThat(instant.getAnnotation(SystemLog.class).businessType()).isEqualTo(BusinessType.INSERT);
    }

    /**
     * 模拟一行属于 dept 20 的文件：带数据范围条件（dept_id IN (10, 11)）的查询看不到它
     */
    private static Answer<Object> onlyUnscoped(Object unscoped, Object scoped) {
        return call -> sql(call.getArgument(0)).contains("\"dept_id\" IN (10, 11)") ? scoped : unscoped;
    }

    private static FileHashQuery hash(String sha256, Long size) {
        return new FileHashQuery(sha256, size);
    }

    private static FileInstantRequest instant(String bizType, Long bizId) {
        return instant(bizType, bizId, "c.png");
    }

    private static FileInstantRequest instant(String bizType, Long bizId, String originalName) {
        return new FileInstantRequest(SHA256, 3L, originalName, bizType, bizId);
    }

    private static <T> T scoped(T target) {
        var factory = new AspectJProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAspect(new DataScopeAspect());
        return factory.getProxy();
    }

    private static LoginUser deptManager() {
        return new LoginUser()
                .setUserId(9L)
                .setUsername("alice")
                .setDeptId(10L)
                .setDeptIds(new LinkedHashSet<>(List.of(10L, 11L)))
                .setDataScope(DataScopeType.CUSTOM.getCode());
    }

    private <T> T inTransaction(Supplier<T> work) {
        return new TransactionTemplate(new SysFileServiceImplTest.NoOpTransactions()).execute(status -> work.get());
    }

    private static FileInfo fresh() {
        return new FileInfo()
                .setOriginalName("b.png")
                .setStorageName("fresh.png")
                .setFilePath("files/fresh")
                .setUrl("http://files/fresh")
                .setSize(3L)
                .setExtension("png")
                .setContentType("image/png")
                .setSha256(SHA256)
                .setStorageType("rustfs")
                .setBucket("bucket");
    }

    private static SysFile row(long id, String bizType, Long bizId) {
        var file = new SysFile();
        file.setId(id);
        file.setOriginalName("a.png");
        file.setStorageName("shared.png");
        file.setFilePath("files/shared");
        file.setUrl("http://files/shared");
        file.setSize(3L);
        file.setExtension("png");
        file.setContentType("image/png");
        file.setSha256(SHA256);
        file.setStorageType("rustfs");
        file.setBucket("bucket");
        file.setBizType(bizType);
        file.setBizId(bizId);
        return file;
    }

    private static String sql(QueryWrapper query) {
        return query.from(SYS_FILE).toSQL(DbType.POSTGRE_SQL);
    }
}
