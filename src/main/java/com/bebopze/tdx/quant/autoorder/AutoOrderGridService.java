package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.*;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 网格条件监控：交易时段内按行情触发，成功标准为触发 + B/S 委托提交核对，
 * 与是否成交无关。基准价只在触发成功（提交核对完成）后推进。
 */
@Slf4j
@Service
public class AutoOrderGridService {

    private static final DateTimeFormatter KEY_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private final String owner = java.util.UUID.randomUUID().toString();

    private final AutoOrderRepository repo;
    private final AutoOrderPlanService planService;
    private final AutoOrderExecutionService executionService;
    private final AutoOrderBroker broker;
    private final AutoOrderTradingCalendar calendar;
    private final boolean liveEnabled;

    public AutoOrderGridService(AutoOrderRepository repo,
                                AutoOrderPlanService planService,
                                AutoOrderExecutionService executionService,
                                AutoOrderBroker broker,
                                AutoOrderTradingCalendar calendar,
                                @org.springframework.beans.factory.annotation.Value("${auto-order.live-enabled:false}") boolean liveEnabled) {
        this.repo = repo;
        this.planService = planService;
        this.executionService = executionService;
        this.broker = broker;
        this.calendar = calendar;
        this.liveEnabled = liveEnabled;
    }

    public void process(LocalDateTime now) {
        if (repo.getControl().isKillSwitch()) return;
        for (Plan plan : repo.findEnabledGridPlans()) {
            try {
                if (!repo.tryLockGrid(plan.getId(), owner, now, now.plusMinutes(5))) continue;
                try {
                    processOne(plan, now);
                } finally {
                    repo.releaseGridLock(plan.getId(), owner);
                }
            } catch (Exception e) {
                log.error("网格计划 {} 处理失败: {}", plan.getId(), e.getMessage(), e);
                repo.addEvent(plan.getId(), null, "GRID_ERROR", now, "网格处理异常", e.getMessage());
            }
        }
    }

    private void processOne(Plan plan, LocalDateTime now) {
        if (plan.getMode() == Mode.LIVE && !liveEnabled) return;
        GridConfig g = plan.getConfig().getGrid();
        if (g == null) return;
        if (!active(plan, g, now)) return;

        String code = code(plan, g);
        List<Position> positions = broker.positions(plan.getAssetType());
        Position selected = null;
        int holding = 0;
        int available = 0;
        for (Position p : positions) {
            if (p == null || !code.equals(p.getCode())) continue;
            if (plan.getAssetType() == AssetType.OPTION && !isRight(p)) continue;
            selected = p;
            holding += p.getHoldingQty() == null ? 0 : p.getHoldingQty();
            available += p.getAvailableQty() == null ? 0 : p.getAvailableQty();
        }

        GridState state = repo.getGridState(plan.getId());
        if (state == null) {
            state = new GridState();
            state.setPlanId(plan.getId());
            state.setBaseline(g.getInitialBaseline());
            state.setVersion(0L);
        }
        Quote quote = broker.quote(plan.getAssetType(), code);
        if (quote == null || quote.getLast() == null) {
            repo.addEvent(plan.getId(), null, "GRID_QUOTE_MISSING", now, "网格行情为空", code);
            return;
        }
        checkQuoteAge(plan, quote, now);

        int pendingBuy = 0;
        int pendingSell = 0;
        if (plan.getMode() == Mode.LIVE) {
            for (BrokerOrder o : broker.todayOrders(plan.getAssetType())) {
                if (o == null || !code.equals(orderCode(o))) continue;
                if (!AutoOrderOrderVerifier.open(o.getStatus())) continue;
                int remaining = (o.getQty() == null ? 0 : o.getQty()) - (o.getFilledQty() == null ? 0 : o.getFilledQty());
                if (remaining <= 0) continue;
                if (isBuySide(o.getSide())) pendingBuy += remaining;
                else if (isSellSide(o.getSide())) pendingSell += remaining;
            }
        }
        state.setPendingBuyQty(pendingBuy);
        state.setPendingSellQty(pendingSell);
        state.setLastPrice(quote.getLast());
        state.setLastQuoteAt(quote.getTime());

        AutoOrderGridCalculator.Decision decision = AutoOrderGridCalculator.evaluate(
                g, state, quote, holding, available, pendingBuy, pendingSell);
        if (!decision.triggered) {
            repo.saveGridState(state);
            return;
        }

        List<PlannedOrder> orders;
        Account account = plan.getAssetType() == AssetType.STOCK ? broker.account(AssetType.STOCK) : broker.account(AssetType.OPTION);
        try {
            orders = executionService.buildGridOrders(plan, g, decision.side, decision.qty, quote, selected, account);
        } catch (Exception e) {
            repo.saveGridState(state);
            pauseGrid(plan, null, now, "网格触发后无法生成订单: " + e.getMessage());
            return;
        }

        Job job = newJob(plan, decision, now, state, quote.getLast());
        long jobId = repo.createJob(job);
        job.setId(jobId);
        Job executed = executionService.executeJob(job, plan, now, orders);
        if (executed.getStatus() == JobStatus.COMPLETED) {
            state.setBaseline(decision.newBaseline);
            state.setLastTriggerAt(now);
            repo.saveGridState(state);
            repo.addEvent(plan.getId(), jobId, "GRID_SUCCESS", now,
                    "网格触发成功：基准价已推进",
                    "side=" + decision.side + ", qty=" + decision.qty + ", grids=" + decision.gridsCrossed
                            + ", newBaseline=" + decision.newBaseline);
        } else {
            repo.saveGridState(state);
            repo.addEvent(plan.getId(), jobId, "GRID_FAILED_NO_BASELINE_ADVANCE", now,
                    "网格触发未成功，不推进基准价", "jobStatus=" + executed.getStatus());
            pauseGrid(plan, jobId, now, "网格触发失败，已暂停计划；需人工确认");
        }
    }

    private boolean active(Plan plan, GridConfig g, LocalDateTime now) {
        if (!plan.isEnabled() || plan.getStatus() != PlanStatus.ENABLED) return false;
        return timeActive(plan, g, now);
    }

    private boolean timeActive(Plan plan, GridConfig g, LocalDateTime now) {
        LocalDate date = now.toLocalDate();
        if (plan.getEffectiveFrom() != null && date.isBefore(plan.getEffectiveFrom())) return false;
        if (plan.getEffectiveTo() != null && date.isAfter(plan.getEffectiveTo())) return false;
        if (g.getValidFrom() != null && date.isBefore(g.getValidFrom())) return false;
        if (g.getValidTo() != null && date.isAfter(g.getValidTo())) return false;
        if (!calendar.isTradingDay(date)) return false;
        if (g.getMonitorDays() == null || !g.getMonitorDays().contains(date.getDayOfWeek().getValue())) return false;
        if (!AutoOrderMarketSession.isContinuousAuction(now)) return false;
        return AutoOrderMarketSession.inWindow(now, g.getMonitorStart(), g.getMonitorEnd());
    }

    private Job newJob(Plan plan, AutoOrderGridCalculator.Decision decision, LocalDateTime now, GridState state, java.math.BigDecimal triggerPrice) {
        Job j = new Job();
        j.setPlanId(plan.getId());
        j.setPlanName(plan.getName());
        j.setOccurrenceKey("GRID-" + plan.getId() + "-" + now.format(KEY_TIME) + "-" + decision.side);
        j.setAssetType(plan.getAssetType());
        j.setSide(decision.side);
        j.setOrderMethod(OrderMethod.GRID);
        j.setMode(plan.getMode());
        j.setStatus(JobStatus.PLANNED);
        j.setTriggerType(TriggerType.GRID);
        j.setScheduledAt(now);
        j.setExecuteAt(now);
        j.setBaselineBefore(state.getBaseline());
        j.setBaselineAfter(decision.newBaseline);
        j.setTriggerPrice(triggerPrice);
        j.setGridsCrossed(decision.gridsCrossed);
        j.setTargetQty(decision.qty);
        j.setSubmittedQty(0);
        j.setCreatedAt(now);
        j.setUpdatedAt(now);
        return j;
    }

    private void pauseGrid(Plan plan, Long jobId, LocalDateTime now, String reason) {
        try {
            planService.pause(plan.getId());
        } catch (Exception e) {
            log.warn("暂停网格计划失败: {}", e.getMessage());
        }
        repo.addEvent(plan.getId(), jobId, "GRID_PAUSED", now, reason, null);
    }

    private void checkQuoteAge(Plan plan, Quote q, LocalDateTime now) {
        if (q == null || q.getTime() == null) return;
        long max = plan.getConfig().getRisk() == null || plan.getConfig().getRisk().getMinQuoteAgeMs() == null
                ? 60000L : plan.getConfig().getRisk().getMinQuoteAgeMs();
        long age = java.time.Duration.between(q.getTime(), now).toMillis();
        if (age > max || age < -max) throw new AutoOrderBusinessException("网格行情已过期: " + q.getCode() + " ageMs=" + age);
    }

    public Preview preview(Plan plan, LocalDateTime now) {
        Preview out = new Preview();
        GridConfig g = plan.getConfig().getGrid();
        if (g == null) throw new AutoOrderBusinessException("网格配置为空");
        if (!timeActive(plan, g, now)) {
            out.getMessages().add("当前不在网格有效期/监控时段/连续竞价时段");
            return out;
        }
        String code = code(plan, g);
        List<Position> positions = broker.positions(plan.getAssetType());
        Position selected = null;
        int holding = 0;
        int available = 0;
        for (Position p : positions) {
            if (p == null || !code.equals(p.getCode())) continue;
            if (plan.getAssetType() == AssetType.OPTION && !isRight(p)) continue;
            selected = p;
            holding += p.getHoldingQty() == null ? 0 : p.getHoldingQty();
            available += p.getAvailableQty() == null ? 0 : p.getAvailableQty();
        }
        GridState state = repo.getGridState(plan.getId());
        if (state == null) {
            state = new GridState();
            state.setPlanId(plan.getId());
            state.setBaseline(g.getInitialBaseline());
            state.setVersion(0L);
        }
        Quote quote = broker.quote(plan.getAssetType(), code);
        int pb = 0;
        int ps = 0;
        if (plan.getMode() == Mode.LIVE) {
            for (BrokerOrder o : broker.todayOrders(plan.getAssetType())) {
                if (o == null || !code.equals(orderCode(o)) || !AutoOrderOrderVerifier.open(o.getStatus())) continue;
                int remaining = (o.getQty() == null ? 0 : o.getQty()) - (o.getFilledQty() == null ? 0 : o.getFilledQty());
                if (remaining <= 0) continue;
                if (isBuySide(o.getSide())) pb += remaining;
                else if (isSellSide(o.getSide())) ps += remaining;
            }
        }
        AutoOrderGridCalculator.Decision d = AutoOrderGridCalculator.evaluate(g, state, quote, holding, available, pb, ps);
        out.setBaselineBefore(state.getBaseline());
        out.setBaselineAfter(d.newBaseline);
        out.setTriggerPrice(quote == null ? null : quote.getLast());
        out.setGridsCrossed(d.gridsCrossed);
        out.getMessages().add(d.triggered ? "将触发 " + d.side + "，数量 " + d.qty : "当前未触发: " + d.reason);
        if (d.triggered) {
            Account account = plan.getAssetType() == AssetType.STOCK ? broker.account(AssetType.STOCK) : broker.account(AssetType.OPTION);
            out.getOrders().addAll(executionService.buildGridOrders(plan, g, d.side, d.qty, quote, selected, account));
        }
        return out;
    }

    private static String code(Plan plan, GridConfig g) {
        return plan.getAssetType() == AssetType.OPTION && g.getHybh() != null ? g.getHybh() : g.getCode();
    }

    private static String orderCode(BrokerOrder o) {
        if (o.getContractCode() != null && !o.getContractCode().isBlank()) return o.getContractCode();
        return o.getCode();
    }

    private static boolean isRight(Position p) {
        return p != null && p.getPositionSide() != null && p.getPositionSide().contains("权利");
    }

    private static boolean isBuySide(String s) {
        if (s == null) return false;
        return s.contains("买") || s.equalsIgnoreCase("B") || s.equalsIgnoreCase("BUY");
    }

    private static boolean isSellSide(String s) {
        if (s == null) return false;
        return s.contains("卖") || s.equalsIgnoreCase("S") || s.equalsIgnoreCase("SELL");
    }
}
