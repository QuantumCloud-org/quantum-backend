package com.alpha.system.mapper;

import com.alpha.system.domain.SysMenu;
import com.mybatisflex.core.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Set;

/**
 * 菜单 Mapper
 */
@Mapper
public interface SysMenuMapper extends BaseMapper<SysMenu> {

    /**
     * 根据用户ID查询权限标识
     */
    Set<String> selectPermsByUserId(@Param("userId") Long userId);

    /**
     * 根据用户ID查询菜单列表（包含所有祖先菜单）
     */
    List<SysMenu> selectMenusByUserId(@Param("userId") Long userId);

    /**
     * 一条语句取 parentId 起的祖先链（只含 id/parent_id）并对链上菜单行加 FOR UPDATE；
     * 到达 menuId 或已访问节点即停止递归，历史脏数据成环也能终止
     */
    List<SysMenu> selectAncestorChainForUpdate(@Param("menuId") Long menuId, @Param("parentId") Long parentId);

}
