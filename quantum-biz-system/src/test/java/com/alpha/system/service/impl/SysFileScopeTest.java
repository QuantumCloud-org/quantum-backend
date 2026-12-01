package com.alpha.system.service.impl;

import com.alpha.file.config.FileProperties;
import com.alpha.file.service.FileStorageService;
import com.alpha.framework.constant.CommonConstants;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.orm.aspect.DataScopeAspect;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.system.domain.SysFile;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.stubbing.Answer;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Supplier;

import static com.alpha.system.domain.table.SysFileTableDef.SYS_FILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 按 id 读 / 下载 / 预览 / 删除只对当前数据范围内的行生效；范围外与不存在一样是 404。
 */
class SysFileScopeTest {

    private final FileStorageService storage = mock(FileStorageService.class);
    private final SysFileServiceImpl service = spy(new SysFileServiceImpl(storage, new SysFileServiceImplTest.NoOpTransactions(), new FileProperties()));

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    void readingAFileOutsideTheDataScopeIsNotFound() {
        UserContext.setUser(deptManager());
        doReturn(row(7L)).when(service).getById(7L);
        doAnswer(onlyUnscoped(row(7L), null)).when(service).getOne(any(QueryWrapper.class));

        assertThatThrownBy(() -> scoped(service).selectById(7L)).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.getCode()).isEqualTo(404));
    }

    @Test
    void readingAFileInsideTheDataScopeReturnsIt() {
        UserContext.setUser(deptManager());
        var visible = row(7L);
        doAnswer(onlyUnscoped(null, visible)).when(service).getOne(any(QueryWrapper.class));

        assertThat(scoped(service).selectById(7L)).isSameAs(visible);

        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service).getOne(query.capture());
        assertThat(sql(query.getValue())).contains("\"id\" = 7").contains("\"dept_id\" IN (10, 11)");
    }

    @Test
    void readingWithoutTheDataScopeAspectFailsClosed() {
        UserContext.setUser(deptManager());
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        doReturn(null).when(service).getOne(query.capture());

        assertThatThrownBy(() -> service.selectById(7L)).isInstanceOf(BizException.class);

        assertThat(sql(query.getValue())).contains("1 = 0");
    }

    @Test
    void superAdminReadsAnyFile() {
        UserContext.setUser(new LoginUser().setUserId(CommonConstants.SUPER_ADMIN_ID).setUsername("admin"));
        var query = ArgumentCaptor.forClass(QueryWrapper.class);
        doReturn(row(7L)).when(service).getOne(query.capture());

        assertThat(scoped(service).selectById(7L).getId()).isEqualTo(7L);

        assertThat(sql(query.getValue())).doesNotContain("dept_id").doesNotContain("1 = 0");
    }

    @Test
    void downloadingAFileOutsideTheDataScopeIsNotFound() {
        UserContext.setUser(deptManager());
        doReturn(row(7L)).when(service).getById(7L);
        doAnswer(onlyUnscoped(row(7L), null)).when(service).getOne(any(QueryWrapper.class));

        assertThatThrownBy(() -> scoped(service).downloadById(7L)).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.getCode()).isEqualTo(404));

        verify(storage, never()).download(any());
    }

    @Test
    void downloadingAFileInsideTheDataScopeStreamsIt() throws IOException {
        UserContext.setUser(deptManager());
        doAnswer(onlyUnscoped(null, row(7L))).when(service).getOne(any(QueryWrapper.class));
        when(storage.download("files/shared")).thenReturn(new ByteArrayInputStream(new byte[]{1, 2}));

        try (var input = scoped(service).downloadById(7L)) {
            assertThat(input.readAllBytes()).containsExactly(1, 2);
        }
    }

    @Test
    void deletingAFileOutsideTheDataScopeIsNotFound() {
        UserContext.setUser(deptManager());
        doReturn(List.of(row(7L))).when(service).listByIds(List.of(7L));
        doAnswer(onlyUnscoped(List.of(row(7L)), List.of())).when(service).list(any(QueryWrapper.class));
        doReturn(true).when(service).removeByIds(any());

        assertThatThrownBy(() -> inTransaction(() -> scoped(service).deleteByIds(List.of(7L))))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));

        verify(service, never()).removeByIds(any());
    }

    @Test
    void deletingAMixOfVisibleAndInvisibleFilesDeletesNothing() {
        UserContext.setUser(deptManager());
        doAnswer(onlyUnscoped(List.of(row(7L), row(8L)), List.of(row(7L)))).when(service).list(any(QueryWrapper.class));
        doReturn(true).when(service).removeByIds(any());

        assertThatThrownBy(() -> inTransaction(() -> scoped(service).deleteByIds(List.of(7L, 8L))))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));

        verify(service, never()).removeByIds(any());
    }

    @Test
    void deletingFilesInsideTheDataScopeRemovesThem() {
        UserContext.setUser(deptManager());
        doAnswer(onlyUnscoped(List.of(), List.of(row(7L)))).when(service).list(any(QueryWrapper.class));
        doReturn(true).when(service).removeByIds(List.of(7L));
        doReturn(true).when(service).exists(any(QueryWrapper.class));

        assertThat(inTransaction(() -> scoped(service).deleteByIds(List.of(7L)))).isEqualTo(1);

        verify(service).removeByIds(List.of(7L));
    }

    /**
     * 模拟属于 dept 20 的行：带数据范围条件（dept_id IN (10, 11)）的查询看不到它
     */
    private static Answer<Object> onlyUnscoped(Object unscoped, Object scoped) {
        return call -> sql(call.getArgument(0)).contains("\"dept_id\" IN (10, 11)") ? scoped : unscoped;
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

    private static SysFile row(long id) {
        var file = new SysFile();
        file.setId(id);
        file.setFilePath("files/shared");
        file.setExtension("png");
        return file;
    }

    private static String sql(QueryWrapper query) {
        return query.from(SYS_FILE).toSQL(DbType.POSTGRE_SQL);
    }
}
