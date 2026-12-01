package com.alpha.orm.interceptor;

import com.alpha.orm.context.DataPermissionContext;
import com.alpha.orm.enums.DataScopeType;
import com.mybatisflex.core.dialect.DbType;
import com.mybatisflex.core.query.CPI;
import com.mybatisflex.core.query.QueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DataPermissionInterceptor 单测。
 * <p>
 * 覆盖 design.md 交付 3 · TDD 分支 ①④：null-user fail-closed 数据面 +
 * DataScopeType 枚举穷尽（critic F2 P0：防未来新增枚举值再造"静默放行"哑弹）。
 */
class DataPermissionInterceptorTest {

    private static final String TABLE = "sys_user";

    @AfterEach
    void cleanup() {
        DataPermissionContext.clear();
    }

    @Test
    void denyAllShouldInjectAlwaysFalseCondition() {
        DataPermissionContext.set(permissionOf(DataScopeType.DENY_ALL));
        QueryWrapper wrapper = QueryWrapper.create().from(TABLE);

        DataPermissionInterceptor.applyDataScope(wrapper, "");

        assertThat(wrapper.toSQL()).contains("1 = 0");
    }

    @Test
    void allShouldNotInjectAnyFilterCondition() {
        DataPermissionContext.set(permissionOf(DataScopeType.ALL));
        QueryWrapper wrapper = QueryWrapper.create().from(TABLE);
        String baseSql = QueryWrapper.create().from(TABLE).toSQL();

        DataPermissionInterceptor.applyDataScope(wrapper, "");

        assertThat(wrapper.toSQL()).isEqualTo(baseSql);
    }

    @Test
    void selfShouldFilterByUserId() {
        DataPermissionContext.set(permissionOf(DataScopeType.SELF));
        QueryWrapper wrapper = QueryWrapper.create().from(TABLE);

        DataPermissionInterceptor.applyDataScope(wrapper, "");

        assertThat(wrapper.toSQL()).contains("create_by").contains("9");
    }

    /**
     * 枚举穷尽回归（critic F2 P0）：
     * 对 DataScopeType 的每一个值，applyDataScope 都必须有确定处理 ——
     * 要么注入具体过滤条件，要么落入 fail-closed 的 "1 = 0" 兜底；
     * 不允许存在"某枚举值不落入任何 case，静默不注入过滤"的哑弹（等价于放行全部数据）。
     * ALL 是唯一合法的"不过滤"例外，由方法开头显式 early-return 处理。
     */
    @ParameterizedTest
    @EnumSource(DataScopeType.class)
    void applyDataScopeShouldHandleEveryEnumValueDeterministically(DataScopeType type) {
        DataPermissionContext.set(permissionOf(type));
        QueryWrapper wrapper = QueryWrapper.create().from(TABLE);
        String baseSql = QueryWrapper.create().from(TABLE).toSQL();

        DataPermissionInterceptor.applyDataScope(wrapper, "");

        if (type == DataScopeType.ALL) {
            assertThat(wrapper.toSQL())
                    .as("ALL 类型是唯一合法的不过滤例外")
                    .isEqualTo(baseSql);
        } else {
            assertThat(wrapper.toSQL())
                    .as("类型 %s 必须注入具体过滤条件或 fail-closed 兜底，不允许静默放行", type)
                    .isNotEqualTo(baseSql);
        }
    }

    /**
     * 字段级 fail-closed 对称（proposals P7）：
     * DEPT 的 deptId、SELF 的 userId 为 null 时必须注入 "1 = 0" 恒假条件，
     * 与 DEPT_AND_CHILD/CUSTOM 的 else 兜底及 DENY_ALL/default 语义对称 ——
     * 正常登录链路值恒在，此分支只在手工构造 permission 或新调用面失误时触达，
     * 触达即拒绝而非静默放行。
     */
    @Test
    void deptWithNullDeptIdShouldFailClosed() {
        DataPermissionContext.DataPermission permission = permissionOf(DataScopeType.DEPT);
        permission.setDeptId(null);
        DataPermissionContext.set(permission);
        QueryWrapper wrapper = QueryWrapper.create().from(TABLE);

        DataPermissionInterceptor.applyDataScope(wrapper, "");

        assertThat(wrapper.toSQL()).contains("1 = 0");
    }

    @Test
    void selfShouldMatchUsernameWhenTheOwnerColumnStoresUsernames() {
        DataPermissionContext.DataPermission permission = permissionOf(DataScopeType.SELF);
        permission.setUsername("alice");
        permission.setUserField("oper_name");
        permission.setMatchUsername(true);
        DataPermissionContext.set(permission);
        QueryWrapper wrapper = QueryWrapper.create().from(TABLE);

        DataPermissionInterceptor.applyDataScope(wrapper, "");

        assertThat(wrapper.toSQL(DbType.POSTGRE_SQL)).contains("\"oper_name\" = 'alice'");
    }

    @Test
    void selfByUsernameWithoutUsernameShouldFailClosed() {
        DataPermissionContext.DataPermission permission = permissionOf(DataScopeType.SELF);
        permission.setMatchUsername(true);
        DataPermissionContext.set(permission);
        QueryWrapper wrapper = QueryWrapper.create().from(TABLE);

        DataPermissionInterceptor.applyDataScope(wrapper, "");

        assertThat(wrapper.toSQL()).contains("1 = 0");
    }

    @Test
    void selfWithNullUserIdShouldFailClosed() {
        DataPermissionContext.DataPermission permission = permissionOf(DataScopeType.SELF);
        permission.setUserId(null);
        DataPermissionContext.set(permission);
        QueryWrapper wrapper = QueryWrapper.create().from(TABLE);

        DataPermissionInterceptor.applyDataScope(wrapper, "");

        assertThat(wrapper.toSQL()).contains("1 = 0");
    }

    @Test
    void deptScopeShouldBindDeptIdsAsParametersOnTheAliasedColumn() {
        DataPermissionContext.DataPermission permission = permissionOf(DataScopeType.CUSTOM);
        permission.setDeptIds(new LinkedHashSet<>(List.of(10L, 11L)));
        DataPermissionContext.set(permission);
        QueryWrapper wrapper = QueryWrapper.create().from(TABLE).as("u");

        DataPermissionInterceptor.applyDataScope(wrapper, "u");

        assertThat(wrapper.toSQL(DbType.POSTGRE_SQL)).contains("\"u\".\"dept_id\" IN (10, 11)");
        assertThat(CPI.getValueArray(wrapper)).containsExactly(10L, 11L);
    }

    @Test
    void missingContextShouldFailClosed() {
        QueryWrapper wrapper = QueryWrapper.create().from(TABLE);

        assertThat(DataPermissionInterceptor.applyDataScope(wrapper, "")).isTrue();

        assertThat(wrapper.toSQL()).contains("1 = 0");
    }

    @Test
    void applyDataScopeShouldReportWhetherItRestrictedTheQuery() {
        assertThat(DataPermissionInterceptor.applyDataScope(QueryWrapper.create().from(TABLE), "")).isTrue();

        DataPermissionContext.set(permissionOf(DataScopeType.ALL));
        assertThat(DataPermissionInterceptor.applyDataScope(QueryWrapper.create().from(TABLE), "")).isFalse();

        DataPermissionContext.set(permissionOf(DataScopeType.SELF));
        assertThat(DataPermissionInterceptor.applyDataScope(QueryWrapper.create().from(TABLE), "")).isTrue();
    }

    private DataPermissionContext.DataPermission permissionOf(DataScopeType type) {
        DataPermissionContext.DataPermission permission = new DataPermissionContext.DataPermission();
        permission.setUserId(9L);
        permission.setDeptId(10L);
        permission.setDeptIds(Set.of(10L, 11L));
        permission.setDataScopeType(type);
        return permission;
    }
}
