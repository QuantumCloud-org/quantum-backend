package com.alpha.system.service;

import com.alpha.file.util.ExcelUtil.ReadRow;
import com.alpha.framework.entity.LoginUser;
import com.alpha.system.domain.SysUser;
import com.alpha.system.dto.request.UserImportRequest;
import com.alpha.system.dto.response.ImportRowResult;
import com.alpha.system.dto.request.UserQuery;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.service.IService;

import java.util.List;

/**
 * 用户服务接口
 */
public interface ISysUserService extends IService<SysUser> {

    /**
     * 分页查询用户
     */
    Page<SysUser> selectUserPage(UserQuery query);

    /**
     * 查询用户列表
     */
    List<SysUser> selectUserList(UserQuery query);

    /**
     * 根据用户名查询用户
     */
    SysUser selectByUsername(String username);

    /**
     * 根据ID查询用户详情（包含角色）
     */
    SysUser selectUserById(Long userId);

    /**
     * 查询部门名称
     */
    String selectDeptNameById(Long deptId);

    /**
     * 新增用户
     */
    Long insertUser(SysUser user, List<Long> roleIds);

    /**
     * 修改用户
     */
    boolean updateUser(SysUser user, List<Long> roleIds);

    /**
     * 删除用户
     */
    boolean deleteUserByIds(List<Long> userIds);

    /**
     * 重置密码
     */
    boolean resetPassword(Long userId, Long version, String password);

    /**
     * 修改本人密码：校验旧密码与强度，成功后清除强制改密标记并使该用户所有会话失效
     */
    void changePassword(Long userId, String oldPassword, String newPassword);

    /**
     * 修改用户状态
     */
    boolean updateStatus(Long userId, Long version, Integer status);

    /**
     * 检查用户名是否唯一
     */
    boolean checkUsernameUnique(String username);

    /**
     * 检查手机号是否唯一
     */
    boolean checkPhoneUnique(String phone, Long excludeId);

    /**
     * 检查邮箱是否唯一
     */
    boolean checkEmailUnique(String email, Long excludeId);

    /**
     * 更新用户登录信息
     */
    void updateLoginInfo(Long userId, LoginUser loginUser);

    /**
     * 单次导入的最大行数（system.user.import-max-rows）
     */
    int importMaxRows();

    /**
     * 导入用户
     */
    List<ImportRowResult> importUsers(List<ReadRow<UserImportRequest>> rows, boolean updateSupport);
}
