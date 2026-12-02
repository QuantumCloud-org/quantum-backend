package com.alpha.system.mapper;

import com.alpha.system.domain.RolePermission;
import com.alpha.system.domain.SysRole;
import com.alpha.system.domain.SysUserRole;
import com.mybatisflex.core.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * 角色 Mapper
 */
@Mapper
public interface SysRoleMapper extends BaseMapper<SysRole> {

    /**
     * 根据用户ID查询角色列表
     */
    List<SysRole> selectRolesByUserId(@Param("userId") Long userId);

    /**
     * 根据用户ID查询角色ID集合
     */
    Set<Long> selectRoleIdsByUserId(@Param("userId") Long userId);

    @Select("""
            <script>
            SELECT DISTINCT m.perms FROM sys_menu m
            JOIN sys_role_menu rm ON rm.menu_id = m.id
            WHERE m.deleted = 0 AND m.perms IS NOT NULL AND m.perms != ''
            AND rm.role_id IN
            <foreach collection="roleIds" item="roleId" open="(" separator="," close=")">#{roleId}</foreach>
            </script>
            """)
    Set<String> selectDelegatedPermissions(@Param("roleIds") Collection<Long> roleIds);

    /**
     * 按角色列出菜单权限标识，一次查询覆盖多个角色，供逐角色委派校验
     */
    @Select("""
            <script>
            SELECT DISTINCT rm.role_id AS role_id, m.perms AS perms FROM sys_menu m
            JOIN sys_role_menu rm ON rm.menu_id = m.id
            WHERE m.deleted = 0 AND m.perms IS NOT NULL AND m.perms != ''
            AND rm.role_id IN
            <foreach collection="roleIds" item="roleId" open="(" separator="," close=")">#{roleId}</foreach>
            </script>
            """)
    List<RolePermission> selectRolePermissions(@Param("roleIds") Collection<Long> roleIds);

    /**
     * 批量查询用户的有效角色关联（角色启用且未删除），与 selectRolesByUserId 同一过滤
     */
    @Select("""
            <script>
            SELECT ur.user_id, ur.role_id FROM sys_user_role ur
            INNER JOIN sys_role r ON r.id = ur.role_id AND r.status = 1 AND r.deleted = 0
            WHERE ur.user_id IN
            <foreach collection="userIds" item="userId" open="(" separator="," close=")">#{userId}</foreach>
            </script>
            """)
    List<SysUserRole> selectActiveUserRoles(@Param("userIds") Collection<Long> userIds);

    /**
     * 按角色列出启用菜单的权限标识，与 selectPermsByUserId 同一过滤
     */
    @Select("""
            <script>
            SELECT DISTINCT rm.role_id AS role_id, m.perms AS perms FROM sys_menu m
            JOIN sys_role_menu rm ON rm.menu_id = m.id
            WHERE m.perms IS NOT NULL AND m.perms != '' AND m.status = 1 AND m.deleted = 0
            AND rm.role_id IN
            <foreach collection="roleIds" item="roleId" open="(" separator="," close=")">#{roleId}</foreach>
            </script>
            """)
    List<RolePermission> selectActiveRolePermissions(@Param("roleIds") Collection<Long> roleIds);

    /**
     * 查询所有正常状态的角色
     */
    @Select("SELECT id, role_name, role_key, order_num, data_scope, status, remark, create_time, create_by, update_time, update_by, deleted, version, dept_id FROM sys_role WHERE status = 1 AND deleted = 0 ORDER BY order_num")
    List<SysRole> selectAllRoles();

    /**
     * 检查角色名称是否存在
     */
    @Select("""
            <script>
            SELECT EXISTS (
                SELECT 1 FROM sys_role WHERE role_name = #{roleName} AND deleted = 0
                <if test="excludeId != null">AND id != #{excludeId}</if>
            )
            </script>
            """)
    boolean checkRoleNameExists(@Param("roleName") String roleName, @Param("excludeId") Long excludeId);

    /**
     * 检查角色标识是否存在
     */
    @Select("""
            <script>
            SELECT EXISTS (
                SELECT 1 FROM sys_role WHERE role_key = #{roleKey} AND deleted = 0
                <if test="excludeId != null">AND id != #{excludeId}</if>
            )
            </script>
            """)
    boolean checkRoleKeyExists(@Param("roleKey") String roleKey, @Param("excludeId") Long excludeId);

    /**
     * 查询角色关联的用户数量
     */
    @Select("SELECT COUNT(*) FROM sys_user_role WHERE role_id = #{roleId}")
    int countUserByRoleId(@Param("roleId") Long roleId);
}
