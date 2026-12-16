package com.bebopze.tdx.quant.autoorder;

import java.time.LocalDate;

/**
 * 交易日历抽象：生产实现可接数据库/交易所日历，测试实现可固定。
 */
@FunctionalInterface
public interface AutoOrderTradingCalendar {
    boolean isTradingDay(LocalDate date);
}
