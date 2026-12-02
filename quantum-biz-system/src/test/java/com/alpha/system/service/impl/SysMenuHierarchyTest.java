package com.alpha.system.service.impl;

import com.alpha.framework.exception.BizException;
import com.alpha.system.domain.SysMenu;
import com.alpha.system.mapper.SysMenuMapper;
import com.alpha.system.mapper.SysRoleMenuMapper;
import com.alpha.system.mapper.SysUserRoleMapper;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.Test;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SysMenuHierarchyTest {
    private final SysMenuMapper menus = mock(SysMenuMapper.class);
    private final SysMenuServiceImpl service = spy(new SysMenuServiceImpl(menus,
            mock(SysRoleMenuMapper.class), mock(SysUserRoleMapper.class), mock(ApplicationEventPublisher.class)));

    @Test
    void cannotReparentMenuBelowItsGrandchild() {
        doReturn(menu(1L, 0L)).when(service).getById(1L);
        when(menus.selectAncestorChainForUpdate(1L, 3L)).thenReturn(List.of(menu(3L, 2L), menu(2L, 1L), menu(1L, 0L)));
        doReturn(true).when(service).checkMenuNameUnique(anyString(), anyLong(), anyLong());
        doReturn(true).when(service).updateById(any(SysMenu.class));

        assertThatThrownBy(() -> service.updateMenu(menu(1L, 3L)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("子孙");

        verify(service, never()).updateById(any(SysMenu.class));
        verify(service, never()).getOne(any(QueryWrapper.class));
    }

    @Test
    void locksTheWholeAncestorChainInOneStatement() {
        doReturn(menu(1L, 0L)).when(service).getById(1L);
        when(menus.selectAncestorChainForUpdate(1L, 2L)).thenReturn(List.of(menu(2L, 3L), menu(3L, 4L), menu(4L, 5L), menu(5L, 0L)));
        doReturn(true).when(service).checkMenuNameUnique(anyString(), anyLong(), anyLong());
        doReturn(true).when(service).updateById(any(SysMenu.class));

        assertThat(service.updateMenu(menu(1L, 2L))).isTrue();

        verify(menus, times(1)).selectAncestorChainForUpdate(anyLong(), anyLong());
        verify(service, never()).getOne(any(QueryWrapper.class));
    }

    @Test
    void historicalCycleAboveTheNewParentIsStillRejected() {
        doReturn(menu(1L, 0L)).when(service).getById(1L);
        when(menus.selectAncestorChainForUpdate(1L, 2L)).thenReturn(List.of(menu(2L, 3L), menu(3L, 2L)));
        doReturn(true).when(service).checkMenuNameUnique(anyString(), anyLong(), anyLong());

        assertThatThrownBy(() -> service.updateMenu(menu(1L, 2L)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("循环");
    }

    @Test
    void chainChangedBeforeTheLockIsRelockedFromTheMovedLink() {
        // 加锁后读到的 3 的父已被并发改成 1（不在第一次锁住的链里）：从 3 起再锁一次，继续检查并识别出子孙
        doReturn(menu(1L, 0L)).when(service).getById(1L);
        when(menus.selectAncestorChainForUpdate(1L, 2L)).thenReturn(List.of(menu(2L, 3L), menu(3L, 9L)));
        when(menus.selectAncestorChainForUpdate(1L, 9L)).thenReturn(List.of(menu(9L, 1L), menu(1L, 0L)));
        doReturn(true).when(service).checkMenuNameUnique(anyString(), anyLong(), anyLong());

        assertThatThrownBy(() -> service.updateMenu(menu(1L, 2L)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("子孙");
    }

    @Test
    void missingParentEndsTheWalkLikeBefore() {
        doReturn(menu(1L, 0L)).when(service).getById(1L);
        when(menus.selectAncestorChainForUpdate(1L, 2L)).thenReturn(List.of());
        doReturn(true).when(service).checkMenuNameUnique(anyString(), anyLong(), anyLong());
        doReturn(true).when(service).updateById(any(SysMenu.class));

        assertThat(service.updateMenu(menu(1L, 2L))).isTrue();
        verify(menus, times(1)).selectAncestorChainForUpdate(anyLong(), anyLong());
    }

    @Test
    void canRepairHistoricalCycleByMovingAMenuToRoot() {
        var stored = menu(1L, 2L);
        doReturn(stored).when(service).getById(1L);
        doReturn(true).when(service).checkMenuNameUnique(anyString(), anyLong(), anyLong());
        doReturn(true).when(service).updateById(any(SysMenu.class));

        assertThat(service.updateMenu(menu(1L, 0L))).isTrue();
        assertThat(stored.getParentId()).isZero();
    }

    private static SysMenu menu(long id, long parentId) {
        var menu = new SysMenu();
        menu.setId(id);
        menu.setParentId(parentId);
        menu.setMenuName("menu");
        menu.setVersion(1L);
        return menu;
    }
}
