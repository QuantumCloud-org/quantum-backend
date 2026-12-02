package com.alpha.system.service.impl;

import com.alpha.framework.constant.CommonConstants;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.enums.SensitiveStrategy;
import com.alpha.framework.exception.BizException;
import com.alpha.framework.context.UserContext;
import com.alpha.orm.context.DataPermissionContext;
import com.alpha.orm.enums.DataScopeType;
import com.alpha.orm.interceptor.DataPermissionInterceptor;
import com.alpha.orm.permission.DataScope;
import com.alpha.system.domain.SysDept;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysUserMapper;
import com.alpha.system.security.UserCacheRefreshEvent;
import com.alpha.system.service.ISysDeptService;
import com.alpha.system.support.TreeBuilder;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.alpha.system.domain.table.SysDeptTableDef.SYS_DEPT;
import static com.alpha.system.domain.table.SysUserTableDef.SYS_USER;

/**
 * 部门服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SysDeptServiceImpl extends ServiceImpl<SysDeptMapper, SysDept> implements ISysDeptService {

    private final SysDeptMapper deptMapper;
    private final SysUserMapper userMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @DataScope(deptField = "id")
    public List<SysDept> selectDeptTree(SysDept query) {
        QueryWrapper wrapper = QueryWrapper.create();
        Long ownDept = UserContext.getDeptId();
        DataPermissionContext.DataPermission permission = DataPermissionContext.get();
        wrapper.and(scope -> {
            // SELF 只按创建人过滤，会把本人所在部门也挡在外面
            if (DataPermissionInterceptor.applyDataScope(scope, "") && permission != null
                    && permission.getDataScopeType() == DataScopeType.SELF && ownDept != null) {
                scope.or(SYS_DEPT.ID.eq(ownDept));
            }
        });

        if (StringUtils.hasText(query.getDeptName())) {
            wrapper.and(SYS_DEPT.DEPT_NAME.like(query.getDeptName()));
        }
        if (query.getStatus() != null) {
            wrapper.and(SYS_DEPT.STATUS.eq(query.getStatus()));
        }

        wrapper.orderBy(SYS_DEPT.PARENT_ID.asc(), SYS_DEPT.ORDER_NUM.asc());

        List<SysDept> depts = list(wrapper);
        return TreeBuilder.buildTree(depts);
    }

    @Override
    public SysDept selectDeptById(Long deptId) {
        return getById(deptId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long insertDept(SysDept dept) {
        // 检查名称唯一性
        if (!checkDeptNameUnique(dept.getDeptName(), dept.getParentId(), null)) {
            throw new BizException("部门名称已存在");
        }

        // 设置祖级列表
        if (dept.getParentId() != 0) {
            SysDept parent = getById(dept.getParentId());
            if (parent == null) {
                throw new BizException("父部门不存在");
            }
            dept.setAncestors(parent.getAncestors() + "," + dept.getParentId());
        } else {
            dept.setAncestors("0");
        }

        save(dept);
        refreshUsersInDepts(ancestorIds(dept.getAncestors()));
        return dept.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateDept(SysDept dept) {
        SysDept oldDept = getById(dept.getId());
        if (oldDept == null) {
            throw new BizException("部门不存在");
        }

        dept.setParentId(normalizeUpdateParentId(
                dept.getId(),
                dept.getParentId(),
                oldDept.getParentId(),
                oldDept.getAncestors()));

        // 检查名称唯一性
        if (!checkDeptNameUnique(dept.getDeptName(), dept.getParentId(), dept.getId())) {
            throw new BizException("部门名称已存在");
        }

        // 非顶级部门不能设置自己为父部门；顶级部门保持根父级时允许保存。
        if (shouldRejectSelfParent(dept.getId(), dept.getParentId(), oldDept.getParentId(), oldDept.getAncestors())) {
            throw new BizException("父部门不能是自己");
        }

        Long originalParentId = oldDept.getParentId();
        String originalAncestors = oldDept.getAncestors();

        // 如果父部门变更，更新祖级列表
        if (!Objects.equals(originalParentId, dept.getParentId())) {
            String newAncestors;
            if (Objects.equals(dept.getParentId(), CommonConstants.ROOT_PARENT_ID)) {
                newAncestors = "0";
            } else {
                SysDept newParent = getById(dept.getParentId());
                if (newParent == null) {
                    throw new BizException("父部门不存在");
                }
                // 不能设置子部门为父部门
                if (Arrays.asList(newParent.getAncestors().split(",")).contains(String.valueOf(dept.getId()))) {
                    throw new BizException("不能设置子部门为父部门");
                }
                newAncestors = newParent.getAncestors() + "," + dept.getParentId();
            }
            oldDept.setAncestors(newAncestors);

            // 更新子部门的祖级列表
            String oldAncestors = originalAncestors + "," + oldDept.getId();
            String newChildAncestors = newAncestors + "," + dept.getId();
            deptMapper.updateChildrenAncestors(oldAncestors, newChildAncestors);
        }
        oldDept.setParentId(dept.getParentId());
        oldDept.setDeptName(dept.getDeptName());
        oldDept.setOrderNum(dept.getOrderNum());
        oldDept.setLeader(dept.getLeader());
        if (dept.getPhone() != null) {
            oldDept.setPhone(dept.getPhone());
        }
        // Older clients may submit the masked value returned by the detail endpoint.
        if (dept.getEmail() != null && !dept.getEmail().equals(SensitiveStrategy.EMAIL.desensitize(oldDept.getEmail()))) {
            oldDept.setEmail(dept.getEmail());
        }
        oldDept.setStatus(dept.getStatus());
        oldDept.setVersion(dept.getVersion());

        boolean updated = updateById(oldDept);
        if (!updated) {
            throw new BizException(ResultCode.DATA_CONFLICT, "部门信息已变更，请刷新后重试");
        }
        // 旧/新祖先链上的用户（本部门及子部门范围）和本部门成员（部门名）的会话都已过期
        Set<Long> affected = new LinkedHashSet<>(ancestorIds(originalAncestors));
        affected.addAll(ancestorIds(oldDept.getAncestors()));
        affected.add(dept.getId());
        refreshUsersInDepts(affected);
        return true;
    }

    static Long normalizeUpdateParentId(Long deptId, Long requestedParentId, Long currentParentId, String currentAncestors) {
        Long normalizedParentId = requestedParentId == null ? CommonConstants.ROOT_PARENT_ID : requestedParentId;

        if (!Objects.equals(deptId, normalizedParentId)) {
            return normalizedParentId;
        }

        if (isCurrentTopLevelDept(deptId, currentParentId, currentAncestors)) {
            return CommonConstants.ROOT_PARENT_ID;
        }

        return normalizedParentId;
    }

    static boolean shouldRejectSelfParent(Long deptId, Long parentId, Long currentParentId, String currentAncestors) {
        return Objects.equals(deptId, parentId)
                && !isCurrentTopLevelDept(deptId, currentParentId, currentAncestors);
    }

    private static boolean isCurrentTopLevelDept(Long deptId, Long currentParentId, String currentAncestors) {
        return currentParentId == null
                || Objects.equals(currentParentId, CommonConstants.ROOT_PARENT_ID)
                || Objects.equals(currentParentId, deptId)
                || currentAncestors != null && "0".equals(currentAncestors.strip());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteDeptById(Long deptId) {
        // 检查是否有子部门
        if (hasChildDept(deptId)) {
            throw new BizException("存在子部门，不能删除");
        }
        // 检查是否有用户
        if (hasUserInDept(deptId)) {
            throw new BizException("部门下存在用户，不能删除");
        }

        SysDept dept = getById(deptId);
        boolean removed = removeById(deptId);
        if (removed) {
            refreshUsersInDepts(ancestorIds(dept.getAncestors()));
        }
        return removed;
    }

    private static List<Long> ancestorIds(String ancestors) {
        if (ancestors == null) {
            return List.of();
        }
        return Arrays.stream(ancestors.split(",", -1)).map(Long::valueOf).toList();
    }

    /**
     * 在线会话里缓存了登录时算好的 deptIds，部门树变化后需按新树重算；
     * 事件由 AFTER_COMMIT 监听器处理，回滚时不会刷新。
     */
    private void refreshUsersInDepts(Collection<Long> deptIds) {
        List<Long> userIds = userMapper.selectListByQueryAs(
                QueryWrapper.create().select(SYS_USER.ID).where(SYS_USER.DEPT_ID.in(deptIds)), Long.class);
        eventPublisher.publishEvent(new UserCacheRefreshEvent(Set.copyOf(userIds)));
    }

    @Override
    public boolean checkDeptNameUnique(String deptName, Long parentId, Long excludeId) {
        return !deptMapper.checkDeptNameExists(deptName, parentId, excludeId);
    }

    @Override
    public boolean hasChildDept(Long deptId) {
        return deptMapper.selectChildCount(deptId) > 0;
    }

    @Override
    public boolean hasUserInDept(Long deptId) {
        return deptMapper.selectUserCount(deptId) > 0;
    }

    @Override
    public Set<Long> selectDeptIdsByRoleId(Long roleId) {
        Set<Long> deptIds = deptMapper.selectDeptIdsByRoleId(roleId);
        return deptIds == null ? Set.of() : deptIds;
    }
}
