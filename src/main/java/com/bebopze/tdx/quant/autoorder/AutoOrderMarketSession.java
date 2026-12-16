package com.bebopze.tdx.quant.autoorder;

import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * A 股股票/ETF/ETF 期权连续竞价时段。调用方另行叠加计划的监控窗口。
 */
public final class AutoOrderMarketSession {

    private AutoOrderMarketSession() {
    }

    public static final LocalTime MORNING_OPEN = LocalTime.of(9, 30);
    public static final LocalTime MORNING_CLOSE = LocalTime.of(11, 30);
    public static final LocalTime AFTERNOON_OPEN = LocalTime.of(13, 0);
    public static final LocalTime CLOSE = LocalTime.of(15, 0);
    public static final LocalTime CALL_AUCTION_OPEN = LocalTime.of(9, 15);
    public static final LocalTime CALL_AUCTION_CLOSE = LocalTime.of(9, 25);

    public static boolean isContinuousAuction(LocalDateTime now) {
        if (now == null) return false;
        LocalTime t = now.toLocalTime();
        return (!t.isBefore(MORNING_OPEN) && !t.isAfter(MORNING_CLOSE))
                || (!t.isBefore(AFTERNOON_OPEN) && !t.isAfter(CLOSE));
    }

    public static boolean isCallAuction(LocalDateTime now) {
        if (now == null) return false;
        LocalTime t = now.toLocalTime();
        return !t.isBefore(CALL_AUCTION_OPEN) && !t.isAfter(CALL_AUCTION_CLOSE);
    }

    /**
     * 严格解析 HH:mm，并判断时间是否在窗口内；窗口两端都包含。
     */
    public static boolean inWindow(LocalDateTime now, String start, String end) {
        if (now == null || start == null || end == null) return false;
        LocalTime s = LocalTime.parse(start);
        LocalTime e = LocalTime.parse(end);
        LocalTime t = now.toLocalTime();
        return !t.isBefore(s) && !t.isAfter(e);
    }
}
