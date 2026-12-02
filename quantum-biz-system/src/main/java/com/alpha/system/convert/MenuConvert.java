package com.alpha.system.convert;

import com.alpha.system.dto.request.MenuCreateRequest;
import com.alpha.system.dto.request.MenuUpdateRequest;
import com.alpha.system.dto.response.TreeSelectVO;
import com.alpha.system.domain.SysMenu;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 菜单转换器
 */
@Component
public class MenuConvert {

    /**
     * 创建请求 -> 实体
     */
    public SysMenu toEntity(MenuCreateRequest request) {
        if (request == null) {
            return null;
        }
        SysMenu menu = new SysMenu();
        menu.setParentId(request.parentId());
        menu.setMenuName(request.menuName());
        menu.setOrderNum(request.orderNum());
        menu.setPath(request.path());
        menu.setComponent(request.component());
        menu.setQueryParam(request.queryParam());
        menu.setIsFrame(request.isFrame());
        menu.setIsCache(request.isCache());
        menu.setMenuType(request.menuType());
        menu.setVisible(request.visible());
        menu.setPerms(request.perms());
        menu.setIcon(request.icon());
        menu.setStatus(request.status());
        menu.setRemark(request.remark());
        return menu;
    }

    /**
     * 更新请求 -> 实体
     */
    public SysMenu toEntity(MenuUpdateRequest request) {
        if (request == null) {
            return null;
        }
        SysMenu menu = new SysMenu();
        menu.setId(request.id());
        menu.setVersion(request.version());
        menu.setParentId(request.parentId());
        menu.setMenuName(request.menuName());
        menu.setOrderNum(request.orderNum());
        menu.setPath(request.path());
        menu.setComponent(request.component());
        menu.setQueryParam(request.queryParam());
        menu.setIsFrame(request.isFrame());
        menu.setIsCache(request.isCache());
        menu.setMenuType(request.menuType());
        menu.setVisible(request.visible());
        menu.setPerms(request.perms());
        menu.setIcon(request.icon());
        menu.setStatus(request.status());
        menu.setRemark(request.remark());
        return menu;
    }

    public List<TreeSelectVO> toTreeSelectList(List<SysMenu> menus) {
        return TreeSelectVO.fromTree(menus, SysMenu::getMenuName);
    }
}
