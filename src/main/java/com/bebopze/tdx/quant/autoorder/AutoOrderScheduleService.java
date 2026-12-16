package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.ExecutionPolicy;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.ScheduleType;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 动态 cron/每日时间解析及下一次运行时间计算。
 */
@Service
public class AutoOrderScheduleService {

    public static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Shanghai");

    public LocalDateTime nextRun(AutoOrderDTOs.Plan plan, LocalDateTime from,
                                 AutoOrderTradingCalendar calendar) {
        if (plan == null || plan.getScheduleType() == null || plan.getScheduleType() == ScheduleType.NONE) {
            return null;
        }
        if (plan.getOrderMethod() == AutoOrderEnums.OrderMethod.GRID) {
            return null;
        }
        if (plan.getScheduleType() == ScheduleType.DAILY) {
            return nextDaily(plan, from, calendar);
        }
        return nextCron(plan, from, calendar);
    }

    private LocalDateTime nextDaily(AutoOrderDTOs.Plan plan, LocalDateTime from,
                                    AutoOrderTradingCalendar calendar) {
        LocalTime time = LocalTime.parse(plan.getTriggerTime());
        LocalDate d = from.toLocalDate();
        for (int i = 0; i < 370; i++) {
            LocalDate date = d.plusDays(i);
            LocalDateTime candidate = date.atTime(time);
            if (!candidate.isAfter(from)) continue;
            if (!inEffective(plan, date)) continue;
            if (calendar != null && !calendar.isTradingDay(date)) continue;
            return candidate;
        }
        return null;
    }

    private LocalDateTime nextCron(AutoOrderDTOs.Plan plan, LocalDateTime from,
                                   AutoOrderTradingCalendar calendar) {
        String expr = plan.getScheduleExpr();
        if (expr == null || expr.isBlank()) {
            throw new IllegalArgumentException("CRON 表达式不能为空");
        }
        String[] parts = expr.trim().split("\\s+");
        if (parts.length == 5) {
            expr = "0 " + expr.trim();
        } else if (parts.length != 6) {
            throw new IllegalArgumentException("仅支持 5 段或 6 段 cron：" + expr);
        }
        ZoneId zone = plan.getTimezone() == null ? DEFAULT_ZONE : ZoneId.of(plan.getTimezone());
        CronExpression cron = CronExpression.parse(expr);
        ZonedDateTime cursor = from.atZone(zone);
        for (int i = 0; i < 1000; i++) {
            ZonedDateTime next = cron.next(cursor);
            if (next == null) return null;
            LocalDateTime ldt = next.toLocalDateTime();
            if (inEffective(plan, ldt.toLocalDate())
                    && (calendar == null || calendar.isTradingDay(ldt.toLocalDate()))) {
                return ldt;
            }
            cursor = next;
        }
        return null;
    }

    public List<LocalDateTime> nextRuns(AutoOrderDTOs.Plan plan, LocalDateTime from,
                                        int count, AutoOrderTradingCalendar calendar) {
        List<LocalDateTime> out = new ArrayList<>();
        LocalDateTime cursor = from;
        for (int i = 0; i < Math.max(0, count); i++) {
            LocalDateTime next = nextRun(plan, cursor, calendar);
            if (next == null) break;
            out.add(next);
            cursor = next;
        }
        return out;
    }

    public LocalDateTime executionAt(AutoOrderDTOs.Plan plan, LocalDateTime trigger) {
        if (plan.getExecutionPolicy() == null
                || plan.getExecutionPolicy() == ExecutionPolicy.SUBMIT_AT_TRIGGER
                || plan.getExecutionPolicy() == ExecutionPolicy.CALL_AUCTION_SUBMIT) {
            return trigger;
        }
        if (trigger == null || plan.getExecutionTime() == null || plan.getExecutionTime().isBlank()) {
            throw new IllegalArgumentException("PREPARE_THEN_SUBMIT 必须配置 executionTime");
        }
        LocalDateTime execute = trigger.toLocalDate().atTime(LocalTime.parse(plan.getExecutionTime()));
        if (!execute.isAfter(trigger)) {
            throw new IllegalArgumentException("executionTime 必须晚于 triggerTime");
        }
        return execute;
    }

    private static boolean inEffective(AutoOrderDTOs.Plan plan, LocalDate date) {
        return (plan.getEffectiveFrom() == null || !date.isBefore(plan.getEffectiveFrom()))
                && (plan.getEffectiveTo() == null || !date.isAfter(plan.getEffectiveTo()));
    }
}
