package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.*;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.*;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 自动下单计划生命周期：配置校验、启停、下次运行、全局开关。
 */
@Slf4j
@Service
public class AutoOrderPlanService {

    private final AutoOrderRepository repo;
    private final AutoOrderScheduleService scheduleService;
    private final AutoOrderTradingCalendar calendar;
    private final boolean liveEnabled;

    public AutoOrderPlanService(AutoOrderRepository repo,
                                AutoOrderScheduleService scheduleService,
                                AutoOrderTradingCalendar calendar,
                                @Value("${auto-order.live-enabled:false}") boolean liveEnabled) {
        this.repo = repo;
        this.scheduleService = scheduleService;
        this.calendar = calendar;
        this.liveEnabled = liveEnabled;
    }

    @PostConstruct
    public void init() {
        try {
            repo.ensureSchema();
            List<Long> interrupted = repo.recoverInterruptedJobs();
            for (Long planId : interrupted) {
                Plan p = repo.findPlan(planId);
                if (p != null) {
                    repo.updatePlanState(planId, PlanStatus.PAUSED, false,
                            "检测到进程重启前中断的 job，已暂停计划；请核对当日委托后恢复");
                    repo.addEvent(planId, null, "RECOVERED_INTERRUPTED", LocalDateTime.now(),
                            "启动恢复：检测到中断 job，计划已暂停", null);
                }
            }
            if (!interrupted.isEmpty()) {
                log.warn("自动下单启动恢复：发现 {} 个中断计划，已暂停待人工核对", interrupted.size());
            }
        } catch (Exception e) {
            log.error("自动下单表初始化失败: {}", e.getMessage(), e);
        }
    }

    public boolean liveEnabled() {
        return liveEnabled;
    }

    public List<Plan> listPlans() {
        return repo.listPlans(200);
    }

    public Plan getPlan(long id) {
        Plan p = repo.findPlan(id);
        if (p == null) throw new AutoOrderBusinessException("计划不存在: " + id);
        return p;
    }

    public Plan createPlan(Plan request) {
        if (request == null) throw new AutoOrderBusinessException("计划请求不能为空");
        normalize(request);
        validate(request);
        request.setId(null);
        request.setEnabled(false);
        request.setStatus(PlanStatus.DRAFT);
        request.setNextRunAt(null);
        request.setLastRunAt(null);
        request.setConsecutiveFailures(0);
        request.setErrorMessage(null);
        request.setCreatedAt(LocalDateTime.now());
        request.setUpdatedAt(LocalDateTime.now());
        long id = repo.createPlan(request);
        repo.addEvent(id, null, "PLAN_CREATED", LocalDateTime.now(), "创建自动下单计划", request.getName());
        return getPlan(id);
    }

    public Plan updatePlan(long id, Plan request) {
        Plan existing = getPlan(id);
        if (existing.getStatus() == PlanStatus.ENABLED) {
            throw new AutoOrderBusinessException("运行中的计划不能直接编辑，请先暂停或禁用");
        }
        if (request == null) throw new AutoOrderBusinessException("计划请求不能为空");
        request.setId(id);
        normalize(request);
        validate(request);
        request.setStatus(existing.getStatus());
        request.setEnabled(false);
        request.setNextRunAt(null);
        request.setConsecutiveFailures(0);
        request.setErrorMessage(null);
        request.setCreatedAt(existing.getCreatedAt());
        request.setUpdatedAt(LocalDateTime.now());
        repo.updatePlan(request);
        repo.addEvent(id, null, "PLAN_UPDATED", LocalDateTime.now(), "更新自动下单计划", request.getName());
        return getPlan(id);
    }

    public Plan enable(long id) {
        Plan p = getPlan(id);
        validate(p);
        if (p.getMode() == Mode.LIVE && !liveEnabled) {
            throw new AutoOrderBusinessException("当前服务未开启 LIVE 自动下单（auto-order.live-enabled=false）");
        }
        LocalDateTime next = null;
        if (p.getOrderMethod() != OrderMethod.GRID) {
            next = scheduleService.nextRun(p, LocalDateTime.now(), calendar);
            if (next == null) throw new AutoOrderBusinessException("没有未来可执行的交易日");
        }
        p.setStatus(PlanStatus.ENABLED);
        p.setEnabled(true);
        p.setNextRunAt(next);
        p.setErrorMessage(null);
        p.setConsecutiveFailures(0);
        repo.updatePlanState(id, PlanStatus.ENABLED, true, null);
        repo.updatePlanNextRun(id, next);
        repo.addEvent(id, null, "PLAN_ENABLED", LocalDateTime.now(), "启用计划", "nextRun=" + next);
        return getPlan(id);
    }

    public Plan pause(long id) {
        Plan p = getPlan(id);
        p.setStatus(PlanStatus.PAUSED);
        p.setEnabled(false);
        p.setNextRunAt(null);
        repo.updatePlanState(id, PlanStatus.PAUSED, false, p.getErrorMessage());
        repo.updatePlanNextRun(id, null);
        repo.addEvent(id, null, "PLAN_PAUSED", LocalDateTime.now(), "暂停计划", null);
        return getPlan(id);
    }

    public Plan disable(long id) {
        Plan p = getPlan(id);
        p.setStatus(PlanStatus.DISABLED);
        p.setEnabled(false);
        p.setNextRunAt(null);
        repo.updatePlanState(id, PlanStatus.DISABLED, false, null);
        repo.updatePlanNextRun(id, null);
        repo.addEvent(id, null, "PLAN_DISABLED", LocalDateTime.now(), "禁用计划", null);
        return getPlan(id);
    }

    public Plan resume(long id) {
        Plan p = getPlan(id);
        if (p.getStatus() != PlanStatus.PAUSED) {
            throw new AutoOrderBusinessException("只有 PAUSED 计划可以恢复");
        }
        return enable(id);
    }

    public void delete(long id) {
        Plan p = getPlan(id);
        if (p.getStatus() == PlanStatus.ENABLED || p.isEnabled()) {
            throw new AutoOrderBusinessException("运行中的计划不能删除，请先暂停或禁用");
        }
        if (!repo.deletePlanIfNoJobs(id)) {
            throw new AutoOrderBusinessException("计划已有历史任务，不能删除；请禁用保留审计");
        }
    }

    public List<LocalDateTime> nextRuns(long id, int count) {
        Plan p = getPlan(id);
        return scheduleService.nextRuns(p, LocalDateTime.now(), Math.max(1, Math.min(count, 20)), calendar);
    }

    public Control control() {
        Control c = repo.getControl();
        c.setLiveEnabled(liveEnabled);
        return c;
    }

    public Control setKillSwitch(boolean kill) {
        repo.setKillSwitch(kill);
        repo.addEvent(null, null, "CONTROL_KILL_SWITCH", LocalDateTime.now(),
                kill ? "开启全局 Kill Switch" : "关闭全局 Kill Switch", null);
        return control();
    }

    public void setTradingDay(LocalDate date, boolean trading, String note) {
        repo.setTradingDay(date, trading, note);
    }

    public void recordJobFailure(Plan p, String error) {
        int failures = (p.getConsecutiveFailures() == null ? 0 : p.getConsecutiveFailures()) + 1;
        int max = p.getConfig().getRisk() == null || p.getConfig().getRisk().getMaxConsecutiveFailures() == null
                ? 3 : p.getConfig().getRisk().getMaxConsecutiveFailures();
        boolean pause = failures >= max;
        PlanStatus status = pause ? PlanStatus.PAUSED : p.getStatus();
        boolean enabled = !pause && p.isEnabled();
        repo.incrementPlanFailure(p.getId(), failures, status, enabled, error);
        if (pause) {
            repo.updatePlanNextRun(p.getId(), null);
            repo.addEvent(p.getId(), null, "PLAN_CIRCUIT_BREAKER", LocalDateTime.now(),
                    "连续失败达到阈值，自动暂停", "failures=" + failures);
        }
    }

    public void recordJobSuccess(Plan p) {
        if (p.getConsecutiveFailures() != null && p.getConsecutiveFailures() > 0) {
            repo.resetPlanFailures(p.getId());
        }
    }

    // ------------------------------------------------------------------ validation/default

    public void normalize(Plan p) {
        if (p.getMode() == null) p.setMode(Mode.DRY_RUN);
        if (p.getAssetType() == null) throw new AutoOrderBusinessException("资产类型不能为空");
        if (p.getOrderMethod() == null) throw new AutoOrderBusinessException("下单方式不能为空");
        if (p.getAccountType() == null || p.getAccountType().isBlank()) {
            p.setAccountType(p.getAssetType() == AssetType.STOCK ? "STOCK_MARGIN" : "OPTION");
        }
        if (p.getTimezone() == null || p.getTimezone().isBlank()) p.setTimezone("Asia/Shanghai");
        if (p.getConfig() == null) p.setConfig(new PlanConfig());
        if (p.getConfig().getSell() == null) p.getConfig().setSell(new SellConfig());
        if (p.getConfig().getRisk() == null) p.getConfig().setRisk(new RiskConfig());
        RiskConfig risk = p.getConfig().getRisk();
        if (risk.getMaxOrdersPerJob() == null) risk.setMaxOrdersPerJob(100);
        if (risk.getMaxOrdersPerDay() == null) risk.setMaxOrdersPerDay(500);
        if (risk.getMaxConsecutiveFailures() == null) risk.setMaxConsecutiveFailures(3);
        if (risk.getMinQuoteAgeMs() == null) risk.setMinQuoteAgeMs(60000L);
        if (risk.getMaxPriceDeviationPct() == null) risk.setMaxPriceDeviationPct(BigDecimal.TEN);
        if (p.getEffectiveFrom() == null) p.setEffectiveFrom(LocalDate.now());
        if (p.getEffectiveTo() == null) p.setEffectiveTo(p.getEffectiveFrom().plusYears(1));

        if (p.getOrderMethod() == OrderMethod.GRID) {
            p.setSide(Side.BOTH);
            p.setScheduleType(ScheduleType.NONE);
            p.setScheduleExpr(null);
            if (p.getExecutionPolicy() == null) p.setExecutionPolicy(ExecutionPolicy.PREPARE_THEN_SUBMIT);
            if (p.getExecutionTime() == null || p.getExecutionTime().isBlank()) p.setExecutionTime("09:30");
            GridConfig g = p.getConfig().getGrid();
            if (g == null) {
                g = new GridConfig();
                p.getConfig().setGrid(g);
            }
            if (g.getMonitorStart() == null || g.getMonitorStart().isBlank()) g.setMonitorStart("09:30");
            if (g.getMonitorEnd() == null || g.getMonitorEnd().isBlank()) g.setMonitorEnd("15:00");
            if (g.getMonitorDays() == null || g.getMonitorDays().isEmpty()) {
                g.setMonitorDays(new java.util.ArrayList<>(List.of(1, 2, 3, 4, 5)));
            }
            if (g.getValidFrom() == null) g.setValidFrom(p.getEffectiveFrom());
            if (g.getValidTo() == null) g.setValidTo(p.getEffectiveTo());
            if (g.getSellPriceMode() == null) g.setSellPriceMode("BID5");
            if (g.getBuyPriceMode() == null) g.setBuyPriceMode("ASK5");
            if (g.getMaxGridsPerTrigger() == null) g.setMaxGridsPerTrigger(10);
            if (p.getBuyMode() == null) p.setBuyMode(BuyMode.ZY_ONLY);
        } else {
            if (p.getSide() == null || p.getSide() == Side.BOTH) {
                throw new AutoOrderBusinessException("固定价/快捷分档必须明确 BUY 或 SELL");
            }
            if (p.getScheduleType() == null || p.getScheduleType() == ScheduleType.NONE) {
                p.setScheduleType(ScheduleType.DAILY);
            }
            if (p.getTriggerTime() == null || p.getTriggerTime().isBlank()) p.setTriggerTime("09:00");
            if (p.getExecutionPolicy() == null) p.setExecutionPolicy(ExecutionPolicy.PREPARE_THEN_SUBMIT);
            if (p.getExecutionTime() == null || p.getExecutionTime().isBlank()) p.setExecutionTime("09:30");
            if (p.getAssetType() == AssetType.STOCK && p.getSide() == Side.BUY && p.getBuyMode() == null) {
                p.setBuyMode(BuyMode.ZY_ONLY);
            }
        }
    }

    public void validate(Plan p) {
        if (p.getName() == null || p.getName().isBlank()) throw new AutoOrderBusinessException("计划名称不能为空");
        if (p.getAssetType() == null) throw new AutoOrderBusinessException("资产类型不能为空");
        if (p.getOrderMethod() == null) throw new AutoOrderBusinessException("下单方式不能为空");
        if (p.getEffectiveFrom() != null && p.getEffectiveTo() != null && p.getEffectiveFrom().isAfter(p.getEffectiveTo())) {
            throw new AutoOrderBusinessException("生效开始日期不能晚于结束日期");
        }

        if (p.getOrderMethod() == OrderMethod.GRID) {
            validateGrid(p);
            return;
        }
        if (p.getSide() == null || p.getSide() == Side.BOTH) throw new AutoOrderBusinessException("请选择买入或卖出");
        if (p.getScheduleType() == null) throw new AutoOrderBusinessException("调度类型不能为空");
        if (p.getScheduleType() == ScheduleType.CRON && (p.getScheduleExpr() == null || p.getScheduleExpr().isBlank())) {
            throw new AutoOrderBusinessException("CRON 表达式不能为空");
        }
        if (p.getScheduleType() == ScheduleType.DAILY) {
            parseTime(p.getTriggerTime(), "triggerTime");
        }
        if (p.getExecutionPolicy() == null) throw new AutoOrderBusinessException("执行策略不能为空");
        if (p.getExecutionPolicy() == ExecutionPolicy.PREPARE_THEN_SUBMIT) {
            LocalTime trigger = parseTime(p.getTriggerTime(), "triggerTime");
            LocalTime execution = parseTime(p.getExecutionTime(), "executionTime");
            if (!execution.isAfter(trigger)) throw new AutoOrderBusinessException("executionTime 必须晚于 triggerTime");
        }
        if (p.getOrderMethod() == OrderMethod.QUICK_TIER) {
            validateQuickTier(p);
        } else {
            validateFixed(p);
        }
    }

    private void validateFixed(Plan p) {
        PlanConfig c = p.getConfig();
        if (c.getFixedPrice() == null || c.getFixedPrice().signum() <= 0) {
            throw new AutoOrderBusinessException("固定价格必须大于 0");
        }
        if (p.getSide() == Side.BUY) {
            if (c.getTargets() == null || c.getTargets().isEmpty()) {
                throw new AutoOrderBusinessException("固定价买入必须配置目标列表");
            }
            for (Target t : c.getTargets()) {
                if (t == null || t.getCode() == null || t.getCode().isBlank()) {
                    throw new AutoOrderBusinessException("固定价买入目标代码不能为空");
                }
                if ((t.getQty() == null || t.getQty() <= 0) && (t.getAmount() == null || t.getAmount().signum() <= 0)) {
                    throw new AutoOrderBusinessException("固定价买入目标必须配置数量或金额: " + t.getCode());
                }
            }
        } else {
            SellConfig s = c.getSell() == null ? new SellConfig() : c.getSell();
            if (s.getSellRatioPct() != null && (s.getSellRatioPct().signum() <= 0
                    || s.getSellRatioPct().compareTo(BigDecimal.valueOf(100)) > 0)) {
                throw new AutoOrderBusinessException("卖出比例必须在 0~100 之间");
            }
            if (!s.isSellAll() && (c.getTargets() == null || c.getTargets().isEmpty())) {
                throw new AutoOrderBusinessException("非全部卖出时必须配置目标列表");
            }
        }
        if (p.getAssetType() == AssetType.OPTION && p.getSide() == Side.SELL) {
            // 期权自动卖出只允许权利仓 SELL_CLOSE，由执行器过滤义务仓。
        }
    }

    private void validateQuickTier(Plan p) {
        if (p.getAssetType() != AssetType.OPTION) {
            throw new AutoOrderBusinessException("快捷分档仅支持 ETF 期权");
        }
        QuickTierConfig q = p.getConfig().getQuick();
        if (q == null) throw new AutoOrderBusinessException("快捷分档配置不能为空");
        if (q.getHybh() == null || q.getHybh().isBlank()) throw new AutoOrderBusinessException("快捷分档必须配置期权合约 hybh");
        if (q.getRangeTotal() == null || q.getRangeTotal() <= 0) throw new AutoOrderBusinessException("快捷分档档数必须大于 0");
        if (q.getPriceRangePct() == null || q.getPriceRangePct().signum() <= 0) throw new AutoOrderBusinessException("快捷分档价格间隔必须大于 0");
        if (q.getAmount() == null || q.getAmount().signum() <= 0) throw new AutoOrderBusinessException("快捷分档每档金额必须大于 0");
        if (q.getBasePriceType() == null || (q.getBasePriceType() != 1 && q.getBasePriceType() != 2)) {
            throw new AutoOrderBusinessException("快捷分档基准价格类型只支持 1-昨收 / 2-实时买一");
        }
        OptionTradeTypeName type = q.getOptionTradeType();
        if (type == null) {
            type = p.getSide() == Side.SELL ? OptionTradeTypeName.SELL_CLOSE : OptionTradeTypeName.BUY_OPEN;
            q.setOptionTradeType(type);
        }
        if (p.getSide() == Side.BUY && type != OptionTradeTypeName.BUY_OPEN) {
            throw new AutoOrderBusinessException("快捷买入只允许 BUY_OPEN");
        }
        if (p.getSide() == Side.SELL && type != OptionTradeTypeName.SELL_CLOSE) {
            throw new AutoOrderBusinessException("快捷卖出只允许 SELL_CLOSE（权利仓）");
        }
    }

    private void validateGrid(Plan p) {
        if (p.getAssetType() == null) throw new AutoOrderBusinessException("网格资产类型不能为空");
        GridConfig g = p.getConfig().getGrid();
        if (g == null) throw new AutoOrderBusinessException("网格配置不能为空");
        if (g.getCode() == null || g.getCode().isBlank()) throw new AutoOrderBusinessException("网格标的不能为空");
        if (p.getAssetType() == AssetType.OPTION && (g.getHybh() == null || g.getHybh().isBlank())) {
            throw new AutoOrderBusinessException("期权网格必须配置 hybh");
        }
        if (g.getInitialBaseline() == null || g.getInitialBaseline().signum() <= 0) {
            throw new AutoOrderBusinessException("初始基准价必须大于 0");
        }
        if (g.getUpPct() == null || g.getUpPct().signum() <= 0 || g.getDownPct() == null || g.getDownPct().signum() <= 0) {
            throw new AutoOrderBusinessException("网格上涨/下跌百分比必须大于 0");
        }
        if (g.getSellQty() == null || g.getSellQty() <= 0 || g.getBuyQty() == null || g.getBuyQty() <= 0) {
            throw new AutoOrderBusinessException("网格卖出/买入数量必须大于 0");
        }
        if (g.getPriceMin() != null && g.getPriceMax() != null && g.getPriceMin().compareTo(g.getPriceMax()) > 0) {
            throw new AutoOrderBusinessException("价格下限不能高于上限");
        }
        if (g.getPositionMin() != null && g.getPositionMax() != null && g.getPositionMin() > g.getPositionMax()) {
            throw new AutoOrderBusinessException("持仓下限不能高于上限");
        }
        if (g.getValidFrom() != null && g.getValidTo() != null && g.getValidFrom().isAfter(g.getValidTo())) {
            throw new AutoOrderBusinessException("网格有效期开始不能晚于结束");
        }
        parseTime(g.getMonitorStart(), "monitorStart");
        parseTime(g.getMonitorEnd(), "monitorEnd");
        if (g.getMonitorDays() == null || g.getMonitorDays().isEmpty()) throw new AutoOrderBusinessException("监控周期不能为空");
        for (Integer d : g.getMonitorDays()) {
            if (d == null || d < 1 || d > 7) throw new AutoOrderBusinessException("监控周期只支持 1-7（周一到周日）");
        }
        if (p.getBuyMode() == null) p.setBuyMode(BuyMode.ZY_ONLY);
    }

    private static LocalTime parseTime(String value, String field) {
        try {
            return LocalTime.parse(value);
        } catch (Exception e) {
            throw new AutoOrderBusinessException(field + " 时间格式必须为 HH:mm");
        }
    }
}
