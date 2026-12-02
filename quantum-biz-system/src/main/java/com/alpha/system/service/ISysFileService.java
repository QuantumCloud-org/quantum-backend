package com.alpha.system.service;

import com.alpha.file.entity.FileInfo;
import com.alpha.system.domain.SysFile;
import com.alpha.system.dto.request.FileInstantRequest;
import com.alpha.system.dto.request.SysFileQuery;
import com.alpha.system.dto.response.UploadPolicyVO;
import com.mybatisflex.core.paginate.Page;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.List;
import java.util.Set;

/**
 * 文件管理服务接口
 */
public interface ISysFileService {

    /** 允许挂载的业务类型白名单 */
    Set<String> ALLOWED_BIZ_TYPES = Set.of(
            "other",
            "avatar",
            "attachment",
            "talent_attachment",
            "talent_template",
            "import",
            "export",
            "icon"
    );

    /**
     * 上传文件并落库
     */
    SysFile upload(MultipartFile file, String bizType, Long bizId, String path);

    /**
     * 批量上传
     */
    List<SysFile> uploadBatch(List<MultipartFile> files, String bizType, Long bizId, String path);

    /**
     * 秒传预检：当前用户数据范围内是否已有同内容（sha256 + size）文件
     */
    boolean existsVisibleCopy(String sha256, Long size);

    /**
     * 秒传：命中当前用户数据范围内的同内容文件则为当前用户新建一行共享其存储对象，未命中抛 404 业务码
     */
    SysFile instantUpload(FileInstantRequest request);

    /**
     * 按 id 查询
     */
    SysFile selectById(Long id);

    /**
     * 分页查询
     */
    Page<SysFile> selectFilePage(SysFileQuery query);

    /**
     * 按 id 下载（返回流）
     */
    InputStream downloadById(Long id);

    /**
     * 按 id 批量删除（同时删存储和数据库）
     */
    int deleteByIds(List<Long> ids);

    /**
     * 按已登记文件路径删除（兼容接口）
     */
    boolean deleteByPath(String path);

    /**
     * 按已登记文件路径检查文件是否存在
     */
    boolean existsByPath(String path);

    /**
     * 把已有 FileInfo 落库（供其他业务模块上传后登记元数据）
     */
    SysFile saveFromFileInfo(FileInfo info, String bizType, Long bizId);

    /**
     * 上传策略（大小上限与允许的扩展名，取自 file.upload.*）
     */
    UploadPolicyVO uploadPolicy();
}
