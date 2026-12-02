package com.alpha.system.service.impl;

/**
 * 日志表的保留期清理约定。
 */
final class LogTimeRange {

    /** 保留期清理每批删除的行数 */
    static final int DELETE_BATCH_SIZE = 5000;

    private LogTimeRange() {
    }
}
