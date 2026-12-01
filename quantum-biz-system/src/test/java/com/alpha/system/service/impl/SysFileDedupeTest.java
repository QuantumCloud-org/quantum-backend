package com.alpha.system.service.impl;

import com.alpha.file.entity.FileInfo;
import com.alpha.file.service.FileStorageService;
import com.alpha.framework.context.UserContext;
import com.alpha.system.domain.SysFile;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import static com.alpha.system.domain.table.SysFileTableDef.SYS_FILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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
    private final SysFileServiceImpl service = spy(new SysFileServiceImpl(storage, new SysFileServiceImplTest.NoOpTransactions()));
    private final MockMultipartFile input = new MockMultipartFile("file", "b.png", "image/png", new byte[]{1, 2, 3});

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    void sameContentForTheSameBizReturnsTheExistingRecordAndDropsTheNewObject() {
        var existing = row(7L, "attachment", 5L);
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(existing).when(service).getOne(any(QueryWrapper.class));

        assertThat(service.upload(input, "attachment", 5L, "files")).isSameAs(existing);

        verify(service, never()).save(any(SysFile.class));
        verify(storage).delete("files/fresh");
        verify(storage, never()).delete("files/shared");
    }

    @Test
    void sameContentForAnotherBizAddsARowOnTheExistingObject() {
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(null).doReturn(row(7L, "avatar", 1L)).when(service).getOne(any(QueryWrapper.class));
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
    void looksUpLiveCopiesBySha256AndSizePreferringTheSameBiz() {
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(null).when(service).getOne(any(QueryWrapper.class));
        doReturn(true).when(service).save(any(SysFile.class));

        service.upload(input, "attachment", 5L, "files");

        var queries = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service, times(2)).getOne(queries.capture());
        assertThat(sql(queries.getAllValues().get(0)))
                .contains("\"sha256\" = '" + SHA256 + "'")
                .contains("\"size\" = 3")
                .contains("\"biz_type\" = 'attachment'")
                .contains("\"biz_id\" = 5");
        assertThat(sql(queries.getAllValues().get(1)))
                .contains("\"sha256\" = '" + SHA256 + "'")
                .contains("\"size\" = 3")
                .doesNotContain("biz_");
    }

    @Test
    void failedRowOnASharedObjectRemovesOnlyTheNewObject() {
        when(storage.upload(input, "files")).thenReturn(fresh());
        doReturn(null).doReturn(row(7L, "avatar", 1L)).when(service).getOne(any(QueryWrapper.class));
        doThrow(new IllegalStateException("db down")).when(service).save(any(SysFile.class));

        assertThatThrownBy(() -> service.upload(input, "attachment", 5L, "files")).hasMessage("db down");

        verify(storage).delete("files/fresh");
        verify(storage, never()).delete("files/shared");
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
