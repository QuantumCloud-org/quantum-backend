package com.alpha.system.mapper;

import com.alpha.system.domain.DeptDescendant;
import com.alpha.system.domain.SysDept;
import com.alpha.system.domain.SysRoleDept;
import com.mybatisflex.core.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * 部门 Mapper
 */
@Mapper
public interface SysDeptMapper extends BaseMapper<SysDept> {

    /**
     * 查询所有子部门ID（包含自身）
     */
    Set<Long> selectChildDeptIds(@Param("deptId") Long deptId);

    /**
     * 根据角色ID查询关联的部门ID
     */
    Set<Long> selectDeptIdsByRoleId(@Param("roleId") Long roleId);

    /**
     * 根据多个角色ID批量查询关联的部门ID
     */
    Set<Long> selectDeptIdsByRoleIds(@Param("roleIds") List<Long> roleIds);

    /**
     * 批量查询角色与自定义数据权限部门的关联
     */
    List<SysRoleDept> selectRoleDepts(@Param("roleIds") Collection<Long> roleIds);

    /**
     * 批量查询多个部门各自的子树（含自身），一条递归 CTE
     */
    List<DeptDescendant> selectDescendants(@Param("deptIds") Collection<Long> deptIds);

    /**
     * 检查部门名称是否存在
     */
    boolean checkDeptNameExists(@Param("deptName") String deptName, @Param("parentId") Long parentId, @Param("excludeId") Long excludeId);

    /**
     * 查询子部门数量
     */
    int selectChildCount(@Param("deptId") Long deptId);

    /**
     * 查询部门下用户数量
     */
    int selectUserCount(@Param("deptId") Long deptId);

    /**
     * 更新子部门的祖级列表
     */
    int updateChildrenAncestors(@Param("oldAncestors") String oldAncestors, @Param("newAncestors") String newAncestors);
    String selectDeptNameById(@Param("deptId") Long deptId);
}
