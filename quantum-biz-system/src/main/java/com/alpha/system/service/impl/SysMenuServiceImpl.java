package com.alpha.system.service.impl;

import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.enums.ResultCode;
import com.alpha.framework.exception.BizException;
import com.alpha.system.domain.SysMenu;
import com.alpha.system.dto.response.RouterVO;
import com.alpha.system.mapper.SysMenuMapper;
import com.alpha.system.mapper.SysRoleMenuMapper;
import com.alpha.system.mapper.SysUserRoleMapper;
import com.alpha.system.service.ISysMenuService;
import com.alpha.system.support.TreeBuilder;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.alpha.system.security.UserCacheRefreshEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.alpha.system.domain.table.SysMenuTableDef.SYS_MENU;
import static com.alpha.system.domain.table.SysRoleMenuTableDef.SYS_ROLE_MENU;

/**
 * 菜单服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SysMenuServiceImpl extends ServiceImpl<SysMenuMapper, SysMenu> implements ISysMenuService {

    private final SysMenuMapper menuMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 目录类型
     */
    private static final String TYPE_DIR = "M";
    /**
     * 菜单类型
     */
    private static final String TYPE_MENU = "C";
    /**
     * 按钮类型
     */
    /**
     * Layout组件
     */
    private static final String LAYOUT = "Layout";
    /**
     * ParentView组件
     */
    private static final String PARENT_VIEW = "ParentView";
    /**
     * InnerLink组件
     */
    private static final String INNER_LINK = "InnerLink";

    @Override
    public List<SysMenu> selectMenuTree(SysMenu query) {
        QueryWrapper wrapper = QueryWrapper.create();

        if (StringUtils.hasText(query.getMenuName())) {
            wrapper.and(SYS_MENU.MENU_NAME.like(query.getMenuName()));
        }
        if (query.getStatus() != null) {
            wrapper.and(SYS_MENU.STATUS.eq(query.getStatus()));
        }

        wrapper.orderBy(SYS_MENU.PARENT_ID.asc(), SYS_MENU.ORDER_NUM.asc());

        List<SysMenu> menus = list(wrapper);
        return TreeBuilder.buildTree(menus);
    }

    @Override
    public List<SysMenu> selectMenuTreeByUserId(Long userId) {
        List<SysMenu> menus;
        // 管理员显示所有菜单
        if (LoginUser.isSuperAdmin(userId)) {
            QueryWrapper wrapper = QueryWrapper.create()
                    .where(SYS_MENU.MENU_TYPE.in(TYPE_DIR, TYPE_MENU))
                    .and(SYS_MENU.STATUS.eq(1))
                    .and(SYS_MENU.DELETED.eq(0))
                    .orderBy(SYS_MENU.PARENT_ID.asc(), SYS_MENU.ORDER_NUM.asc());
            menus = list(wrapper);
        } else {
            menus = menuMapper.selectMenusByUserId(userId);
        }
        return TreeBuilder.buildTree(menus);
    }

    @Override
    public Set<Long> selectMenuIdsByRoleId(Long roleId) {
        QueryWrapper wrapper = QueryWrapper.create()
                .select(SYS_ROLE_MENU.MENU_ID)
                .where(SYS_ROLE_MENU.ROLE_ID.eq(roleId));
        return roleMenuMapper.selectListByQueryAs(wrapper, Long.class).stream().collect(Collectors.toSet());
    }

    @Override
    public SysMenu selectMenuById(Long menuId) {
        return getById(menuId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long insertMenu(SysMenu menu) {
        menu.setParentId(normalizeParentId(menu.getParentId()));
        menu.setOrderNum(normalizeOrderNum(menu.getOrderNum()));

        // 检查名称唯一
        if (!checkMenuNameUnique(menu.getMenuName(), menu.getParentId(), null)) {
            throw new BizException("菜单名称已存在");
        }

        save(menu);
        return menu.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateMenu(SysMenu menu) {
        SysMenu oldMenu = getById(menu.getId());
        if (oldMenu == null) {
            throw new BizException("菜单不存在");
        }

        // parentId/orderNum 缺省时保留旧值，避免误将菜单移到根或清零排序
        Long effectiveParentId = menu.getParentId() != null
                ? normalizeParentId(menu.getParentId())
                : oldMenu.getParentId();
        Integer effectiveOrderNum = menu.getOrderNum() != null
                ? normalizeOrderNum(menu.getOrderNum())
                : oldMenu.getOrderNum();

        // 检查名称唯一
        if (!checkMenuNameUnique(menu.getMenuName(), effectiveParentId, menu.getId())) {
            throw new BizException("菜单名称已存在");
        }

        // 不能设置自己为父菜单
        if (java.util.Objects.equals(menu.getId(), effectiveParentId)) {
            throw new BizException("父菜单不能是自己");
        }
        if (!Objects.equals(oldMenu.getParentId(), effectiveParentId)) {
            checkParentAncestry(menu.getId(), effectiveParentId);
        }

        // 对比旧菜单，perms/status/menuType 变更时失效关联用户会话
        boolean securityFieldChanged = (
                !java.util.Objects.equals(oldMenu.getPerms(), menu.getPerms())
                || !java.util.Objects.equals(oldMenu.getStatus(), menu.getStatus())
                || !java.util.Objects.equals(oldMenu.getMenuType(), menu.getMenuType())
        );

        oldMenu.setParentId(effectiveParentId);
        oldMenu.setMenuName(menu.getMenuName());
        oldMenu.setOrderNum(effectiveOrderNum);
        oldMenu.setPath(menu.getPath());
        oldMenu.setComponent(menu.getComponent());
        oldMenu.setQueryParam(menu.getQueryParam());
        oldMenu.setIsFrame(menu.getIsFrame());
        oldMenu.setIsCache(menu.getIsCache());
        oldMenu.setMenuType(menu.getMenuType());
        oldMenu.setVisible(menu.getVisible());
        oldMenu.setPerms(menu.getPerms());
        oldMenu.setIcon(menu.getIcon());
        oldMenu.setStatus(menu.getStatus());
        oldMenu.setRemark(menu.getRemark());
        oldMenu.setVersion(menu.getVersion());

        boolean result = updateById(oldMenu);
        if (!result) {
            throw new BizException(ResultCode.DATA_CONFLICT, "菜单信息已变更，请刷新后重试");
        }

        if (securityFieldChanged) {
            Set<Long> roleIds = roleMenuMapper.selectRoleIdsByMenuId(menu.getId());
            Set<Long> userIds = collectUserIdsByRoleIds(roleIds);
            if (!userIds.isEmpty()) {
                eventPublisher.publishEvent(new UserCacheRefreshEvent(userIds));
            }
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteMenuById(Long menuId) {
        SysMenu targetMenu = getById(menuId);
        if (targetMenu == null) {
            throw new BizException("菜单不存在");
        }

        List<Long> branchMenuIds = collectBranchMenuIds(menuId);
        Set<Long> roleIds = roleMenuMapper.selectRoleIdsByMenuIds(branchMenuIds);
        Set<Long> affectedUserIds = collectUserIdsByRoleIds(roleIds);

        if (!branchMenuIds.isEmpty()) {
            roleMenuMapper.deleteByMenuIds(branchMenuIds);
        }

        boolean removed = removeByIds(branchMenuIds);
        if (removed && !affectedUserIds.isEmpty()) {
            eventPublisher.publishEvent(new UserCacheRefreshEvent(affectedUserIds));
        }
        return removed;
    }

    @Override
    public boolean checkMenuNameUnique(String menuName, Long parentId, Long excludeId) {
        Long normalizedParentId = normalizeParentId(parentId);
        QueryWrapper wrapper = QueryWrapper.create()
                .where(SYS_MENU.MENU_NAME.eq(menuName))
                .and(SYS_MENU.PARENT_ID.eq(normalizedParentId))
                .and(SYS_MENU.DELETED.eq(0))
                .and(excludeId != null ? SYS_MENU.ID.ne(excludeId) : null);
        return !exists(wrapper);
    }

    @Override
    public List<RouterVO> buildRouters(List<SysMenu> menus) {
        List<RouterVO> routers = new LinkedList<>();
        for (SysMenu menu : menus) {
            RouterVO router = new RouterVO();
            router.setHidden(menu.getVisible() == 0);
            router.setName(getRouteName(menu));
            router.setPath(getRouterPath(menu));
            router.setComponent(getComponent(menu));
            router.setQuery(menu.getQueryParam());
            router.setMeta(buildMeta(menu));

            List<SysMenu> childMenus = menu.getChildren();
            if (!CollectionUtils.isEmpty(childMenus)) {
                router.setAlwaysShow(true);
                router.setRedirect("noRedirect");
                router.setChildren(buildRouters(childMenus));
            } else if (isMenuFrame(menu)) {
                router.setMeta(null);
                List<RouterVO> childrenList = new ArrayList<>();
                RouterVO children = new RouterVO();
                children.setPath(menu.getPath());
                children.setComponent(menu.getComponent());
                children.setName(StringUtils.capitalize(menu.getPath()));
                children.setMeta(buildMeta(menu));
                children.setQuery(menu.getQueryParam());
                childrenList.add(children);
                router.setChildren(childrenList);
            } else if (menu.getParentId() == 0 && isInnerLink(menu)) {
                router.setMeta(buildMeta(menu));
                router.setPath("/");
                List<RouterVO> childrenList = new ArrayList<>();
                RouterVO children = new RouterVO();
                String routerPath = innerLinkReplaceEach(menu.getPath());
                children.setPath(routerPath);
                children.setComponent(INNER_LINK);
                children.setName(StringUtils.capitalize(routerPath));
                children.setMeta(buildMeta(menu));
                childrenList.add(children);
                router.setChildren(childrenList);
            }

            routers.add(router);
        }
        return routers;
    }

    /**
     * 构建路由元信息
     */
    private RouterVO.MetaVO buildMeta(SysMenu menu) {
        boolean requiresAuth = StringUtils.hasText(menu.getPerms());
        return new RouterVO.MetaVO(
                menu.getMenuName(),
                menu.getIcon(),
                menu.getIsCache() == 0,
                menu.getPath(),
                requiresAuth,
                menu.getPerms(),
                null
        );
    }

    /**
     * 获取路由名称
     */
    private String getRouteName(SysMenu menu) {
        String routerName = StringUtils.capitalize(menu.getPath());
        if (isMenuFrame(menu)) {
            routerName = "";
        }
        return routerName;
    }

    /**
     * 获取路由地址
     */
    private String getRouterPath(SysMenu menu) {
        String routerPath = menu.getPath();
        // 内链打开外网方式
        if (menu.getParentId() != 0 && isInnerLink(menu)) {
            routerPath = innerLinkReplaceEach(routerPath);
        }
        // 非外链并且是一级目录
        if (menu.getParentId() == 0 && TYPE_DIR.equals(menu.getMenuType()) && menu.getIsFrame() == 0) {
            routerPath = "/" + menu.getPath();
        } else if (isMenuFrame(menu)) {
            routerPath = "/";
        }
        return routerPath;
    }

    /**
     * 获取组件信息
     */
    private String getComponent(SysMenu menu) {
        String component = LAYOUT;
        if (StringUtils.hasLength(menu.getComponent()) && !isMenuFrame(menu)) {
            component = menu.getComponent();
        } else if (!StringUtils.hasLength(menu.getComponent()) && menu.getParentId() != 0 && isInnerLink(menu)) {
            component = INNER_LINK;
        } else if (!StringUtils.hasLength(menu.getComponent()) && isParentView(menu)) {
            component = PARENT_VIEW;
        }
        return component;
    }

    /**
     * 是否为菜单内部跳转
     */
    private boolean isMenuFrame(SysMenu menu) {
        return menu.getParentId() == 0 && TYPE_MENU.equals(menu.getMenuType()) && menu.getIsFrame() == 0;
    }

    /**
     * 是否为内链组件
     */
    private boolean isInnerLink(SysMenu menu) {
        return menu.getIsFrame() == 0 && menu.getPath() != null && menu.getPath().startsWith("http");
    }

    /**
     * 是否为parent_view组件
     */
    private boolean isParentView(SysMenu menu) {
        return menu.getParentId() != 0 && TYPE_DIR.equals(menu.getMenuType());
    }

    /**
     * 内链域名特殊字符替换
     */
    private String innerLinkReplaceEach(String path) {
        String result = StringUtils.replace(path, "http://", "");
        result = StringUtils.replace(result, "https://", "");
        result = StringUtils.replace(result, "www.", "");
        return StringUtils.replace(result, ".", "/");
    }

    private Long normalizeParentId(Long parentId) {
        return parentId == null ? 0L : parentId;
    }

    /**
     * 一条语句锁住新父菜单起的整条祖先链，再在内存中沿 parent_id 走链，判定与逐层查询一致。
     * <p>
     * 并发防环：CTE 按语句快照取链，外层 FOR UPDATE 等锁后返回的是最新已提交的 parent_id。
     * 若走链时遇到不在已锁集合里的节点，说明链在加锁前被并发改动，从该节点起再锁一次；
     * 因此走过的每一环都持锁到本事务提交，两个相向的移动不会同时通过校验。
     */
    private void checkParentAncestry(Long menuId, Long parentId) {
        Map<Long, Long> lockedParents = new HashMap<>();
        Set<Long> lockedFrom = new HashSet<>();
        Set<Long> visited = new HashSet<>();
        while (parentId != null && parentId != 0L) {
            if (parentId.equals(menuId)) {
                throw new BizException("父菜单不能是当前菜单的子孙菜单");
            }
            if (!visited.add(parentId)) {
                throw new BizException("所选父菜单的层级存在循环");
            }
            if (!lockedParents.containsKey(parentId) && lockedFrom.add(parentId)) {
                // Keep inspected parent links stable until the move commits.
                menuMapper.selectAncestorChainForUpdate(menuId, parentId)
                        .forEach(link -> lockedParents.put(link.getId(), link.getParentId()));
            }
            parentId = lockedParents.get(parentId);
        }
    }

    private Integer normalizeOrderNum(Integer orderNum) {
        return orderNum == null ? 0 : orderNum;
    }

    private List<Long> collectBranchMenuIds(Long menuId) {
        QueryWrapper wrapper = QueryWrapper.create()
                .select(SYS_MENU.ID, SYS_MENU.PARENT_ID)
                .where(SYS_MENU.DELETED.eq(0))
                .orderBy(SYS_MENU.PARENT_ID.asc(), SYS_MENU.ORDER_NUM.asc());
        List<SysMenu> menus = list(wrapper);

        if (menus.stream().noneMatch(menu -> Objects.equals(menu.getId(), menuId))) {
            throw new BizException("菜单不存在");
        }
        Map<Long, List<SysMenu>> childrenByParent = TreeBuilder.groupByParent(menus);
        var pending = new java.util.ArrayDeque<Long>();
        var visited = new java.util.LinkedHashSet<Long>();
        pending.add(menuId);
        while (!pending.isEmpty()) {
            Long next = pending.removeFirst();
            if (visited.add(next)) {
                childrenByParent.getOrDefault(next, List.of()).forEach(child -> pending.addLast(child.getId()));
            }
        }
        return List.copyOf(visited);
    }

    private Set<Long> collectUserIdsByRoleIds(Set<Long> roleIds) {
        return CollectionUtils.isEmpty(roleIds) ? Set.of() : userRoleMapper.selectUserIdsByRoleIds(roleIds);
    }
}
