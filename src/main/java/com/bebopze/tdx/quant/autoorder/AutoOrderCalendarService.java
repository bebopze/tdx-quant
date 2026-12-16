package com.bebopze.tdx.quant.autoorder;

import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * 交易日判断：优先 ao_trade_calendar，未维护时按工作日兜底。
 */
@Service
public class AutoOrderCalendarService implements AutoOrderTradingCalendar {

    private final AutoOrderRepository repo;

    public AutoOrderCalendarService(AutoOrderRepository repo) {
        this.repo = repo;
    }

    @Override
    public boolean isTradingDay(LocalDate date) {
        Boolean override = repo.getTradingDayOverride(date);
        if (override != null) return override;
        DayOfWeek d = date.getDayOfWeek();
        return d != DayOfWeek.SATURDAY && d != DayOfWeek.SUNDAY;
    }
}
