package com.alpha.system.controller;

import jakarta.validation.constraints.Size;
import com.alpha.file.util.ExcelUtil;
import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.Result;
import com.alpha.framework.exception.BizException;
import com.alpha.logging.annotation.SystemLog;
import com.alpha.logging.enums.BusinessType;
import com.alpha.orm.entity.PageResult;
import com.alpha.security.annotation.RequiresPermission;
import com.alpha.system.convert.UserConvert;
import com.alpha.system.domain.SysUser;
import com.alpha.system.dto.request.ChangePasswordRequest;
import com.alpha.system.dto.request.ResetPasswordRequest;
import com.alpha.system.dto.request.UserCreateRequest;
import com.alpha.system.dto.request.UserImportRequest;
import com.alpha.system.dto.request.UserQuery;
import com.alpha.system.dto.request.UserStatusUpdateRequest;
import com.alpha.system.dto.request.UserUpdateRequest;
import com.alpha.system.dto.response.UserEditVO;
import com.alpha.system.dto.response.UserExportVO;
import com.alpha.system.dto.response.ImportRowResult;
import com.alpha.system.security.UserImportException;
import com.alpha.system.dto.response.UserVO;
import com.alpha.system.service.ISysRoleService;
import com.alpha.system.service.ISysUserService;
import com.mybatisflex.core.paginate.Page;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 用户管理 Controller
 */
@Slf4j
@Tag(name = "用户管理")
@RestController
@RequestMapping("/system/user")
@RequiredArgsConstructor
public class SysUserController {

    private final ISysUserService userService;
    private final ISysRoleService roleService;
    private final UserConvert userConvert;

    @Operation(summary = "分页查询用户")
    @SystemLog(title = "用户管理", businessType = BusinessType.SELECT)
    @RequiresPermission("system:user:list")
    @GetMapping("/list")
    public Result<PageResult<UserVO>> list(@Validated UserQuery query) {
        Page<SysUser> pageResult = userService.selectUserPage(query);
        PageResult<UserVO> voPage = PageResult.of(pageResult, userConvert::toVO);
        return Result.ok(voPage);
    }

    @Operation(summary = "查询用户详情")
    @SystemLog(title = "用户管理", businessType = BusinessType.SELECT)
    @RequiresPermission("system:user:query")
    @GetMapping("/{userId}")
    public Result<UserEditVO> getInfo(@PathVariable Long userId) {
        SysUser user = userService.selectUserById(userId);
        UserEditVO vo = userConvert.toEditVO(user);
        if (vo != null && vo.getDeptId() != null) {
            vo.setDeptName(userService.selectDeptNameById(vo.getDeptId()));
        }
        return Result.ok(vo);
    }

    @Operation(summary = "新增用户")
    @SystemLog(title = "用户管理", businessType = BusinessType.INSERT)
    @RequiresPermission("system:user:add")
    @PostMapping
    public Result<Long> add(@Validated @RequestBody UserCreateRequest request) {
        SysUser user = userConvert.toEntity(request);
        return Result.ok(userService.insertUser(user, request.roleIds()));
    }

    @Operation(summary = "修改用户")
    @SystemLog(title = "用户管理", businessType = BusinessType.UPDATE)
    @RequiresPermission("system:user:edit")
    @PutMapping
    public Result<Void> edit(@Validated @RequestBody UserUpdateRequest request) {
        SysUser user = userConvert.toEntity(request);
        userService.updateUser(user, request.roleIds());
        return Result.ok();
    }

    @Operation(summary = "删除用户")
    @SystemLog(title = "用户管理", businessType = BusinessType.DELETE)
    @RequiresPermission("system:user:remove")
    @DeleteMapping("/{userIds}")
    public Result<Void> remove(@PathVariable @Size(max = 500, message = "单次最多操作 500 条") List<Long> userIds) {
        userService.deleteUserByIds(userIds);
        return Result.ok();
    }

    @Operation(summary = "重置密码")
    @SystemLog(title = "用户管理", businessType = BusinessType.IMPORT)
    @RequiresPermission("system:user:resetPwd")
    @PutMapping("/resetPwd")
    public Result<Void> resetPwd(@Validated @RequestBody ResetPasswordRequest request) {
        userService.resetPassword(request.userId(), request.version(), request.password());
        return Result.ok();
    }

    @Operation(summary = "修改本人密码")
    @SystemLog(title = "个人中心", businessType = BusinessType.UPDATE)
    @PutMapping("/profile/password")
    public Result<Void> changePassword(@Validated @RequestBody ChangePasswordRequest request) {
        userService.changePassword(UserContext.getUserId(), request.oldPassword(), request.newPassword());
        return Result.ok();
    }

    @Operation(summary = "修改状态")
    @SystemLog(title = "用户管理", businessType = BusinessType.UPDATE)
    @RequiresPermission("system:user:edit")
    @PutMapping("/changeStatus")
    public Result<Void> changeStatus(@Validated @RequestBody UserStatusUpdateRequest request) {
        userService.updateStatus(request.userId(), request.version(), request.status());
        return Result.ok();
    }

    @Operation(summary = "查询用户角色")
    @SystemLog(title = "用户管理", businessType = BusinessType.SELECT)
    @RequiresPermission("system:user:query")
    @GetMapping("/{userId}/roles")
    public Result<Set<Long>> getUserRoles(@PathVariable Long userId) {
        // selectUserById 内含读侧数据域校验，域外用户在此被拒绝
        SysUser user = userService.selectUserById(userId);
        if (user == null) {
            return Result.fail("用户不存在");
        }
        return Result.ok(roleService.selectRoleIdsByUserId(userId));
    }

    @Operation(summary = "导入用户")
    @SystemLog(title = "用户管理", businessType = BusinessType.IMPORT)
    @RequiresPermission("system:user:import")
    @PostMapping("/import")
    public Result<List<ImportRowResult>> importData(MultipartFile file, boolean updateSupport) {
        if (file == null || file.isEmpty()) {
            return Result.fail("请选择要导入的Excel文件");
        }

        try {
            var rows = ExcelUtil.read(file.getInputStream(), UserExportVO.class, userService.importMaxRows());
            if (rows.isEmpty()) {
                return Result.fail("Excel文件中没有数据");
            }

            return Result.ok(userService.importUsers(rows.stream().map(this::toImportRequest).toList(), updateSupport));
        } catch (UserImportException e) {
            Result<List<ImportRowResult>> result = Result.fail(e.getCode(), e.getMessage());
            result.setData(e.getRows());
            return result;
        } catch (BizException e) {
            return Result.fail(e.getMessage());
        } catch (Exception e) {
            log.error("导入用户失败", e);
            return Result.fail("导入用户失败，请检查文件格式");
        }
    }

    @Operation(summary = "导出用户")
    @SystemLog(title = "用户管理", businessType = BusinessType.EXPORT)
    @RequiresPermission("system:user:export")
    @PostMapping("/export")
    public void export(UserQuery query, HttpServletResponse response) {
        List<SysUser> userList = userService.selectUserList(query);
        List<UserExportVO> voList = userConvert.toExportVOList(userList);
        Map<Long, Set<Long>> roleIdsByUserId = roleService.selectRoleIdsByUserIds(userList.stream()
                .map(SysUser::getId)
                .toList());
        for (int i = 0; i < userList.size(); i++) {
            voList.get(i).setRoleIds(formatRoleIds(roleIdsByUserId.get(userList.get(i).getId())));
        }

        com.alpha.file.util.ExcelUtil.export(response, "用户列表", UserExportVO.class, voList);
    }

    private ExcelUtil.ReadRow<UserImportRequest> toImportRequest(ExcelUtil.ReadRow<UserExportVO> row) {
        var vo = row.data();
        if (vo == null) {
            return new ExcelUtil.ReadRow<>(row.number(), null, row.error());
        }
        Integer sex = convertSexLabel(vo.getSexLabel());
        Integer status = convertStatusLabel(vo.getStatusLabel());
        List<Long> roleIds = null;
        String error = null;
        try {
            roleIds = parseRoleIds(vo.getRoleIds());
        } catch (BizException e) {
            error = e.getMessage();
        }
        var user = new UserImportRequest(vo.getUsername(), vo.getNickname(), vo.getPhone(), vo.getEmail(),
                sex, vo.getDeptId(), status, roleIds, null);
        return new ExcelUtil.ReadRow<>(row.number(), user, error);
    }

    private Integer convertSexLabel(String sexLabel) {
        return !StringUtils.hasText(sexLabel) ? null : userConvert.convertSex(sexLabel.trim());
    }

    private Integer convertStatusLabel(String statusLabel) {
        return !StringUtils.hasText(statusLabel) ? null : userConvert.convertStatus(statusLabel.trim());
    }

    private List<Long> parseRoleIds(String roleIds) {
        if (!StringUtils.hasText(roleIds)) {
            return null;
        }
        try {
            return Arrays.stream(roleIds.split("[,，;；\\s]+"))
                    .filter(StringUtils::hasText)
                    .map(String::trim)
                    .map(Long::valueOf)
                    .distinct()
                    .toList();
        } catch (NumberFormatException e) {
            throw new BizException("角色ID列表格式不正确");
        }
    }

    private String formatRoleIds(Set<Long> roleIds) {
        if (CollectionUtils.isEmpty(roleIds)) {
            return "";
        }
        return roleIds.stream()
                .sorted()
                .map(String::valueOf)
                .collect(Collectors.joining(","));
    }
}
