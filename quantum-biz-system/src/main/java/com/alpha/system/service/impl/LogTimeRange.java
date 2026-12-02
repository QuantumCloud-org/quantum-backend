package com.alpha.system.service.impl;

import java.time.LocalDateTime;

/**
 * 日志表的查询与清理约定。
 */
final class LogTimeRange {

    /** 列表未给起始时间时只查最近 30 天；要看更早的日志需显式传 beginTime */
    static final int DEFAULT_DAYS = 30;

    /** 保留期清理每批删除的行数 */
    static final int DELETE_BATCH_SIZE = 5000;

    private LogTimeRange() {
    }

    static LocalDateTime defaultBegin() {
        return LocalDateTime.now().minusDays(DEFAULT_DAYS);
    }
}
