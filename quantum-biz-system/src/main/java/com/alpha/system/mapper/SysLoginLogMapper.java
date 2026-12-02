package com.alpha.system.mapper;

import com.alpha.system.domain.SysLoginLog;
import com.mybatisflex.core.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 登录日志 Mapper
 */
@Mapper
public interface SysLoginLogMapper extends BaseMapper<SysLoginLog> {

    /**
     * 清空登录日志
     */
    @Delete("TRUNCATE TABLE sys_login_log")
    void cleanLoginLog();

    /**
     * 按主键分批删除早于 cutoff 的登录日志，单批最多 limit 行
     */
    @Delete("""
            DELETE FROM sys_login_log WHERE info_id IN (
                SELECT info_id FROM sys_login_log WHERE login_time < #{cutoff} LIMIT #{limit}
            )
            """)
    int deleteBatchBefore(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);
}