package com.alpha.system.mapper;

import com.alpha.logging.entity.SysOperLog;
import com.mybatisflex.core.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;


/**
 * 操作日志 Mapper
 */
@Mapper
public interface SysOperLogMapper extends BaseMapper<SysOperLog> {

    /**
     * 清空操作日志
     */
    @Delete("TRUNCATE TABLE sys_oper_log")
    void cleanOperLog();

    /**
     * 按主键分批删除早于 cutoff 的操作日志，单批最多 limit 行，避免一条大 DELETE 长时间持锁
     */
    @Delete("""
            DELETE FROM sys_oper_log WHERE oper_id IN (
                SELECT oper_id FROM sys_oper_log WHERE oper_time < #{cutoff} LIMIT #{limit}
            )
            """)
    int deleteOperLogBatchBefore(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);
}
