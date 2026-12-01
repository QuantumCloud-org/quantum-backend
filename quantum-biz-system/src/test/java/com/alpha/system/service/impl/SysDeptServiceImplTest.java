package com.alpha.system.service.impl;

import com.alpha.framework.exception.BizException;
import com.alpha.system.domain.SysDept;
import com.alpha.system.mapper.SysDeptMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class SysDeptServiceImplTest {

    private final SysDeptMapper deptMapper = mock(SysDeptMapper.class);
    private final SysDeptServiceImpl service = spy(new SysDeptServiceImpl(deptMapper));

    @Test
    void movingUnderAParentWhoseAncestorsMerelyContainTheIdDigitsIsAllowed() {
        // 部门 1 移到部门 20 下：20 的祖先串 "0,10" 含子串 "1"，但 1 并不是 20 的祖先
        doReturn(dept(1L, 0L, "0")).when(service).getById(1L);
        doReturn(dept(20L, 10L, "0,10")).when(service).getById(20L);
        doReturn(true).when(service).updateById(any(SysDept.class));

        assertThat(service.updateDept(dept(1L, 20L, null))).isTrue();

        verify(deptMapper).updateChildrenAncestors("0,1", "0,10,20,1");
    }

    @Test
    void movingUnderADescendantIsRejected() {
        doReturn(dept(1L, 0L, "0")).when(service).getById(1L);
        doReturn(dept(5L, 3L, "0,1,3")).when(service).getById(5L);

        assertThatThrownBy(() -> service.updateDept(dept(1L, 5L, null)))
                .isInstanceOf(BizException.class)
                .hasMessage("不能设置子部门为父部门");
    }

    private static SysDept dept(Long id, Long parentId, String ancestors) {
        var dept = new SysDept();
        dept.setId(id);
        dept.setParentId(parentId);
        dept.setAncestors(ancestors);
        dept.setDeptName("dept-" + id);
        return dept;
    }

    @Test
    void normalizeUpdateParentIdShouldMapTopLevelSelfReferenceToRoot() {
        assertThat(SysDeptServiceImpl.normalizeUpdateParentId(100L, 100L, 0L, "0"))
                .isEqualTo(0L);
        assertThat(SysDeptServiceImpl.normalizeUpdateParentId(100L, 100L, 100L, "0"))
                .isEqualTo(0L);
    }

    @Test
    void normalizeUpdateParentIdShouldKeepNonRootSelfReferenceForValidation() {
        assertThat(SysDeptServiceImpl.normalizeUpdateParentId(100L, 100L, 99L, "0,99"))
                .isEqualTo(100L);
    }

    @Test
    void normalizeUpdateParentIdShouldMapBlankParentToRoot() {
        assertThat(SysDeptServiceImpl.normalizeUpdateParentId(100L, null, 0L, "0"))
                .isEqualTo(0L);
    }

    @Test
    void shouldRejectSelfParentShouldAllowRootDeptKeepingRootParent() {
        assertThat(SysDeptServiceImpl.shouldRejectSelfParent(0L, 0L, 0L, "0"))
                .isFalse();
    }

    @Test
    void shouldRejectSelfParentShouldRejectNonTopLevelDept() {
        assertThat(SysDeptServiceImpl.shouldRejectSelfParent(100L, 100L, 99L, "0,99"))
                .isTrue();
    }
}
