package com.alpha.system.service.impl;

import com.alpha.framework.context.UserContext;
import com.alpha.framework.entity.LoginUser;
import com.alpha.framework.exception.BizException;
import com.alpha.security.config.SecurityProperties;
import com.alpha.system.config.SystemUserProperties;
import com.alpha.system.domain.SysUser;
import com.alpha.system.dto.request.UserQuery;
import com.alpha.system.mapper.SysDeptMapper;
import com.alpha.system.mapper.SysUserMapper;
import com.alpha.system.mapper.SysUserRoleMapper;
import com.alpha.system.security.LoginFailureLimiter;
import com.alpha.system.security.RoleDelegationPolicy;
import com.mybatisflex.core.query.CPI;
import com.mybatisflex.core.query.QueryWrapper;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

/** 导出行数上限取自 system.user.export-max-rows：N 行放行，N+1 行拒绝且提示 N。 */
class UserExportLimitTest {

    private static final int LIMIT = 3;

    private final SystemUserProperties limits = new SystemUserProperties();
    private final List<QueryWrapper> queries = new ArrayList<>();

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void exportBeyondConfiguredLimitIsRejectedWithTheLimit() {
        var service = serviceReturning(LIMIT + 1);

        assertThatThrownBy(() -> service.selectUserList(new UserQuery()))
                .isInstanceOf(BizException.class)
                .hasMessage("导出最多 " + LIMIT + " 行，请缩小查询范围");
        assertThat(CPI.getLimitRows(queries.getFirst())).isEqualTo(LIMIT + 1L);
    }

    /** 上限 +1 的探测行数按 long 计算，不因 int 溢出变成负数。 */
    @Test
    void probeRowIsOverflowSafe() {
        var service = serviceReturning(1);
        limits.setExportMaxRows(Integer.MAX_VALUE);

        service.selectUserList(new UserQuery());

        assertThat(CPI.getLimitRows(queries.getFirst())).isEqualTo(Integer.MAX_VALUE + 1L);
    }

    @Test
    void exportAtConfiguredLimitPasses() {
        var service = serviceReturning(LIMIT);

        assertThat(service.selectUserList(new UserQuery())).hasSize(LIMIT);
    }

    private SysUserServiceImpl serviceReturning(int rows) {
        limits.setExportMaxRows(LIMIT);
        UserContext.setUser(new LoginUser().setUserId(1L).setUsername("admin"));
        var service = spy(new SysUserServiceImpl(mock(SysUserMapper.class), mock(SysDeptMapper.class),
                mock(SysUserRoleMapper.class), mock(PasswordEncoder.class), new SecurityProperties(),
                mock(ApplicationEventPublisher.class), Validation.buildDefaultValidatorFactory().getValidator(),
                mock(RoleDelegationPolicy.class), mock(LoginFailureLimiter.class), limits));
        doAnswer(call -> {
            queries.add(call.getArgument(0));
            return LongStream.rangeClosed(1, rows).mapToObj(UserExportLimitTest::user).toList();
        }).when(service).list(any(QueryWrapper.class));
        return service;
    }

    private static SysUser user(long id) {
        var user = new SysUser();
        user.setId(id);
        user.setUsername("user" + id);
        return user;
    }
}
