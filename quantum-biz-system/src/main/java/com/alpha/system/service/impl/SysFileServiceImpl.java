package com.alpha.system.service.impl;

import cn.hutool.core.util.StrUtil;
import com.alpha.file.config.FileProperties;
import com.alpha.file.entity.FileInfo;
import com.alpha.file.service.FileStorageService;
import com.alpha.file.util.FileUtils;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.exception.BizException;
import com.alpha.orm.interceptor.DataPermissionInterceptor;
import com.alpha.orm.permission.DataScope;
import com.alpha.system.domain.SysFile;
import com.alpha.system.dto.request.FileInstantRequest;
import com.alpha.system.dto.request.SysFileQuery;
import com.alpha.system.dto.response.UploadPolicyVO;
import com.alpha.system.mapper.SysFileMapper;
import com.alpha.system.service.ISysFileService;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static com.alpha.system.domain.table.SysFileTableDef.SYS_FILE;

/**
 * 文件管理服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SysFileServiceImpl extends ServiceImpl<SysFileMapper, SysFile> implements ISysFileService {

    private final FileStorageService fileStorageService;
    private final PlatformTransactionManager transactionManager;
    private final FileProperties fileProperties;

    /**
     * 白名单统一小写、去重并保持配置顺序；同时出现在禁止名单中的扩展名上传必被拒绝，不对外宣称。
     */
    @Override
    public UploadPolicyVO uploadPolicy() {
        FileProperties.Upload upload = fileProperties.getUpload();
        List<String> forbidden = upload.getForbiddenExtensions().stream()
                .map(ext -> ext.trim().toLowerCase(Locale.ROOT))
                .toList();
        List<String> allowed = upload.getAllowedExtensions().stream()
                .map(ext -> ext.trim().toLowerCase(Locale.ROOT))
                .filter(ext -> !ext.isEmpty() && !forbidden.contains(ext))
                .distinct()
                .toList();
        return new UploadPolicyVO(upload.getMaxSize(), allowed);
    }

    @Override
    public SysFile upload(MultipartFile file, String bizType, Long bizId, String path) {
        return storeAndPersist(List.of(file), bizType, bizId, path).getFirst();
    }

    @Override
    public List<SysFile> uploadBatch(List<MultipartFile> files, String bizType, Long bizId, String path) {
        if (files == null || files.isEmpty()) {
            throw new BizException("文件列表不能为空");
        }
        return storeAndPersist(files, bizType, bizId, path);
    }

    /**
     * 存储 IO（单文件可达数十 MB）放在事务外，避免全程占用数据库连接；
     * 元数据在一个短事务里落库，回滚时补偿删除本次已存的全部对象。
     */
    private List<SysFile> storeAndPersist(List<MultipartFile> files, String bizType, Long bizId, String path) {
        String normalizedBiz = normalizeBizType(bizType);
        List<FileInfo> stored = new ArrayList<>(files.size());
        try {
            for (MultipartFile f : files) {
                stored.add(fileStorageService.upload(f, path));
            }
        } catch (RuntimeException e) {
            stored.forEach(this::cleanupUploadedFile);
            throw e;
        }
        AtomicBoolean began = new AtomicBoolean();
        try {
            return persistStored(stored, normalizedBiz, bizId, began);
        } catch (RuntimeException e) {
            // 事务未开启（如拿不到连接）时回滚同步不会注册，需在这里补偿
            if (!began.get()) {
                stored.forEach(this::cleanupUploadedFile);
            }
            throw e;
        }
    }

    /**
     * 同内容（sha256 + size）已有存活行时复用其存储对象，刚写入的对象在提交后删除；
     * 并发同内容上传可能各存一份，后续上传会收敛到其中一份。
     */
    private List<SysFile> persistStored(List<FileInfo> stored, String normalizedBiz, Long bizId, AtomicBoolean began) {
        List<FileInfo> duplicates = new ArrayList<>();
        return new TransactionTemplate(transactionManager).execute(status -> {
            began.set(true);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int completion) {
                    if (completion == STATUS_COMMITTED) {
                        duplicates.forEach(SysFileServiceImpl.this::cleanupUploadedFile);
                    } else if (completion == STATUS_ROLLED_BACK) {
                        stored.forEach(SysFileServiceImpl.this::cleanupUploadedFile);
                    } else if (completion == STATUS_UNKNOWN) {
                        stored.forEach(info -> log.warn("上传事务结果未知，保留文件待对账 | path={} | biz={}:{}",
                                info.getFilePath(), normalizedBiz, bizId));
                    }
                }
            });
            List<SysFile> result = new ArrayList<>(stored.size());
            for (FileInfo info : stored) {
                SysFile copy = findCopy(() -> sameContent(info.getSha256(), info.getSize()), normalizedBiz, bizId);
                if (copy == null) {
                    result.add(saveFromFileInfo(info, normalizedBiz, bizId));
                } else {
                    duplicates.add(info);
                    result.add(attach(copy, info, normalizedBiz, bizId));
                }
            }
            return result;
        });
    }

    /**
     * 先找同业务的副本（可直接返回），再找任意副本（复用其存储对象）
     */
    private SysFile findCopy(Supplier<QueryWrapper> sameContent, String bizType, Long bizId) {
        QueryWrapper sameBiz = sameContent.get()
                .and(SYS_FILE.BIZ_TYPE.eq(bizType))
                .and(bizId == null ? SYS_FILE.BIZ_ID.isNull() : SYS_FILE.BIZ_ID.eq(bizId));
        // 锁住被复用的存活行（删除是 UPDATE 软删）：删除先提交则 READ COMMITTED 重检看不到该行，改存新对象；
        // 我们先锁则删除方的 UPDATE 等到我们提交，其 afterCommit 引用检查会看到新行而保留对象
        SysFile copy = getOne(sameBiz.limit(1).forUpdate());
        return copy != null ? copy : getOne(sameContent.get().limit(1).forUpdate());
    }

    /**
     * 只复用当前存储后端（rustfs 还须同 bucket）上的对象：切换后端后旧 path 在新后端下载不到
     */
    private QueryWrapper sameContent(String sha256, Long size) {
        String storageType = fileProperties.getStorageType().toLowerCase();
        return QueryWrapper.create()
                .where(SYS_FILE.SHA256.eq(sha256))
                .and(SYS_FILE.SIZE.eq(size))
                .and(SYS_FILE.STORAGE_TYPE.eq(storageType))
                .and(SYS_FILE.BUCKET.eq(fileProperties.getRustfs().getBucket()).when("rustfs".equals(storageType)));
    }

    /**
     * 秒传只命中当前用户数据范围内可见的文件，仅凭哈希拿不到他人文件
     */
    private QueryWrapper visibleSameContent(String sha256, Long size) {
        QueryWrapper wrapper = sameContent(sha256, size);
        DataPermissionInterceptor.applyDataScope(wrapper, "");
        return wrapper;
    }

    @Override
    @DataScope
    public boolean existsVisibleCopy(String sha256, Long size) {
        return exists(visibleSameContent(sha256, size));
    }

    @Override
    @DataScope
    @Transactional(rollbackFor = Exception.class)
    public SysFile instantUpload(FileInstantRequest request) {
        String normalizedBiz = normalizeBizType(request.getBizType());
        SysFile copy = findCopy(() -> visibleSameContent(request.getSha256(), request.getSize()),
                normalizedBiz, request.getBizId());
        if (copy == null) {
            throw new BizException(ResultCode.DATA_NOT_FOUND, "未找到可秒传的文件");
        }
        // 文件名由客户端自报，扩展名必须与副本一致并在上传白名单内，否则可把图片挂成 .html 等
        String extension = FileUtils.getExtension(request.getOriginalName());
        FileUtils.validateExtension(extension, fileProperties);
        if (!extension.equalsIgnoreCase(copy.getExtension())) {
            throw new BizException(ResultCode.PARAM_ERROR, "文件扩展名与内容不一致");
        }
        FileInfo claimed = new FileInfo()
                .setOriginalName(request.getOriginalName())
                .setSize(copy.getSize())
                .setExtension(copy.getExtension())
                .setContentType(copy.getContentType())
                .setSha256(copy.getSha256())
                .setUploadTime(LocalDateTime.now());
        return attach(copy, claimed, normalizedBiz, request.getBizId());
    }

    /**
     * 同业务已挂载则返回原记录，否则新建一行指向副本的存储对象
     */
    private SysFile attach(SysFile copy, FileInfo info, String bizType, Long bizId) {
        if (bizType.equals(copy.getBizType()) && Objects.equals(bizId, copy.getBizId())) {
            return copy;
        }
        FileInfo shared = new FileInfo()
                .setOriginalName(info.getOriginalName())
                .setSize(info.getSize())
                .setExtension(info.getExtension())
                .setContentType(info.getContentType())
                .setSha256(info.getSha256())
                .setUploadTime(info.getUploadTime())
                .setStorageName(copy.getStorageName())
                .setFilePath(copy.getFilePath())
                .setUrl(copy.getUrl())
                .setStorageType(copy.getStorageType())
                .setBucket(copy.getBucket());
        return saveFromFileInfo(shared, bizType, bizId);
    }

    /**
     * 范围外与不存在同样返回 404，不泄露其他部门文件是否存在
     */
    @Override
    @DataScope
    public SysFile selectById(Long id) {
        QueryWrapper wrapper = QueryWrapper.create().where(SYS_FILE.ID.eq(id));
        DataPermissionInterceptor.applyDataScope(wrapper, "");
        SysFile entity = getOne(wrapper);
        if (entity == null) {
            throw new BizException(ResultCode.DATA_NOT_FOUND, "文件不存在");
        }
        return entity;
    }

    @Override
    @DataScope
    public Page<SysFile> selectFilePage(SysFileQuery query) {
        QueryWrapper wrapper = buildQueryWrapper(query);
        DataPermissionInterceptor.applyDataScope(wrapper, "");
        return page(query.getPage(), wrapper);
    }

    @Override
    @DataScope
    public InputStream downloadById(Long id) {
        SysFile entity = selectById(id);
        return fileStorageService.download(entity.getFilePath());
    }

    /**
     * 任一 id 不在数据范围内（或不存在）则整批 404，不做部分删除
     */
    @Override
    @DataScope
    @Transactional(rollbackFor = Exception.class)
    public int deleteByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        QueryWrapper wrapper = QueryWrapper.create().where(SYS_FILE.ID.in(ids));
        DataPermissionInterceptor.applyDataScope(wrapper, "");
        List<SysFile> files = list(wrapper);
        if (files.size() < ids.stream().distinct().count()) {
            throw new BizException(ResultCode.DATA_NOT_FOUND, "文件不存在");
        }
        return deleteFiles(files);
    }

    private int deleteFiles(List<SysFile> files) {
        if (files.isEmpty()) {
            return 0;
        }
        if (!removeByIds(files.stream().map(SysFile::getId).toList())) {
            throw new BizException("文件记录删除失败");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                // The committing transaction's resources are still bound during this callback.
                var readReferences = new TransactionTemplate(transactionManager);
                readReferences.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                readReferences.setReadOnly(true);
                files.stream().map(SysFile::getFilePath).distinct()
                        .forEach(path -> deleteUnreferencedObject(path, readReferences));
            }
        });
        return files.size();
    }

    private void deleteUnreferencedObject(String path, TransactionTemplate readReferences) {
        try {
            Boolean referenced = readReferences.execute(status ->
                    exists(QueryWrapper.create().where(SYS_FILE.FILE_PATH.eq(path))));
            if (Boolean.FALSE.equals(referenced) && !fileStorageService.delete(path)) {
                log.warn("文件记录已删除，存储清理失败 | path={}", path);
            }
        } catch (RuntimeException e) {
            log.warn("文件记录已删除，存储清理失败 | path={}", path, e);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteByPath(String path) {
        if (StrUtil.isBlank(path)) {
            return false;
        }
        List<SysFile> files = list(QueryWrapper.create().where(SYS_FILE.FILE_PATH.eq(path.trim())));
        return deleteFiles(files) > 0;
    }

    @Override
    public boolean existsByPath(String path) {
        if (StrUtil.isBlank(path)) {
            return false;
        }
        SysFile entity = findByPath(path);
        return entity != null && fileStorageService.exists(entity.getFilePath());
    }

    private SysFile findByPath(String path) {
        return getOne(QueryWrapper.create().where(SYS_FILE.FILE_PATH.eq(path.trim())).limit(1));
    }

    @Override
    public SysFile saveFromFileInfo(FileInfo info, String bizType, Long bizId) {
        String normalizedBiz = normalizeBizType(bizType);
        SysFile entity = new SysFile();
        entity.setOriginalName(info.getOriginalName());
        entity.setStorageName(info.getStorageName());
        entity.setFilePath(info.getFilePath());
        entity.setUrl(info.getUrl());
        entity.setSize(info.getSize());
        entity.setExtension(info.getExtension());
        entity.setContentType(info.getContentType());
        entity.setSha256(info.getSha256());
        entity.setStorageType(info.getStorageType());
        entity.setBucket(info.getBucket());
        entity.setBizType(normalizedBiz);
        entity.setBizId(bizId);
        entity.setUploadBy(UserContext.getUserId());
        entity.setDeptId(UserContext.getDeptId());
        entity.setUploadTime(info.getUploadTime());
        save(entity);
        log.info("文件落库 | id={} | name={} | size={}B | biz={}:{}",
                entity.getId(), entity.getOriginalName(), entity.getSize(), normalizedBiz, bizId);
        return entity;
    }

    private String normalizeBizType(String bizType) {
        if (StrUtil.isBlank(bizType)) {
            return "other";
        }
        String normalized = bizType.trim().toLowerCase();
        if (!ALLOWED_BIZ_TYPES.contains(normalized)) {
            throw new BizException("非法的业务类型: " + bizType);
        }
        return normalized;
    }

    private void cleanupUploadedFile(FileInfo info) {
        if (info == null || StrUtil.isBlank(info.getFilePath())) {
            return;
        }
        try {
            if (!fileStorageService.delete(info.getFilePath())) {
                log.warn("上传失败后的文件补偿删除未成功 | path={}", info.getFilePath());
            }
        } catch (Exception cleanupError) {
            log.warn("上传失败后的文件补偿删除异常 | path={}", info.getFilePath(), cleanupError);
        }
    }

    private QueryWrapper buildQueryWrapper(SysFileQuery query) {
        return QueryWrapper.create()
                .where(SYS_FILE.ORIGINAL_NAME.like(query.getOriginalName())
                        .when(StrUtil.isNotBlank(query.getOriginalName())))
                .and(SYS_FILE.EXTENSION.eq(query.getExtension())
                        .when(StrUtil.isNotBlank(query.getExtension())))
                .and(SYS_FILE.BIZ_TYPE.eq(query.getBizType())
                        .when(StrUtil.isNotBlank(query.getBizType())))
                .and(SYS_FILE.BIZ_ID.eq(query.getBizId())
                        .when(query.getBizId() != null))
                .and(SYS_FILE.UPLOAD_BY.eq(query.getUploadBy())
                        .when(query.getUploadBy() != null))
                .and(SYS_FILE.UPLOAD_TIME.ge(query.getBeginTime())
                        .when(query.getBeginTime() != null))
                .and(SYS_FILE.UPLOAD_TIME.le(query.getEndTime())
                        .when(query.getEndTime() != null))
                .orderBy(SYS_FILE.UPLOAD_TIME.desc());
    }
}
