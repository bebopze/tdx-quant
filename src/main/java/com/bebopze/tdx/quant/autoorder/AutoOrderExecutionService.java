package com.bebopze.tdx.quant.autoorder;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.*;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.*;
import com.bebopze.tdx.quant.common.util.StockUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 订单编排/执行/核对。核心安全规则：
 * - 只有 DRY_RUN 或显式 live-enabled 才可能调用券商下单
 * - 先 submit，再用当日委托列表核对；不依赖成交
 * - 超时/UNKNOWN 不重复提交
 * - 融资+担保拆分按第一优先级、第二优先级顺序提交
 */
@Slf4j
@Service
public class AutoOrderExecutionService {

    private final AutoOrderRepository repo;
    private final AutoOrderPlanService planService;
    private final AutoOrderBroker broker;
    private final boolean liveEnabled;
    private final int verifyAttempts;
    private final long verifyDelayMs;

    public AutoOrderExecutionService(AutoOrderRepository repo,
                                     AutoOrderPlanService planService,
                                     AutoOrderBroker broker,
                                     @Value("${auto-order.live-enabled:false}") boolean liveEnabled,
                                     @Value("${auto-order.verify-attempts:5}") int verifyAttempts,
                                     @Value("${auto-order.verify-delay-ms:200}") long verifyDelayMs) {
        this.repo = repo;
        this.planService = planService;
        this.broker = broker;
        this.liveEnabled = liveEnabled;
        this.verifyAttempts = Math.max(1, verifyAttempts);
        this.verifyDelayMs = Math.max(0, verifyDelayMs);
    }

    public List<Position> positions(AssetType type) {
        return broker.positions(type);
    }

    public Quote quote(AssetType type, String code) {
        return broker.quote(type, code);
    }

    /**
     * 预演固定价/快捷分档（不提交）。网格由 GridService 预演。
     */
    public Preview previewScheduled(Plan plan, LocalDateTime now) {
        try {
            return buildScheduled(plan, now);
        } catch (Exception e) {
            Preview p = new Preview();
            p.getMessages().add(e.getMessage());
            return p;
        }
    }

    public Preview buildScheduled(Plan plan, LocalDateTime now) {
        return plan.getOrderMethod() == OrderMethod.QUICK_TIER
                ? buildQuick(plan, now)
                : buildFixed(plan, now);
    }

    // ------------------------------------------------------------------ scheduled builders

    private Preview buildFixed(Plan plan, LocalDateTime now) {
        Preview out = new Preview();
        PlanConfig cfg = plan.getConfig();
        BigDecimal fixedPrice = cfg.getFixedPrice();
        if (fixedPrice == null || fixedPrice.signum() <= 0) throw new AutoOrderBusinessException("固定价格不可用");

        if (plan.getSide() == Side.SELL) {
            List<Position> positions = broker.positions(plan.getAssetType());
            Map<String, Position> map = new HashMap<>();
            for (Position p : positions) {
                if (p != null && p.getCode() != null) map.put(p.getCode(), p);
            }
            List<String> targetCodes = new ArrayList<>();
            if (cfg.getTargets() != null && !cfg.getTargets().isEmpty()) {
                for (Target t : cfg.getTargets()) if (t != null && t.getCode() != null) targetCodes.add(t.getCode());
            } else if (cfg.getSell() != null && cfg.getSell().isSellAll()) {
                targetCodes.addAll(map.keySet());
            } else {
                throw new AutoOrderBusinessException("非全部卖出必须有目标");
            }
            for (String code : targetCodes) {
                Position pos = map.get(code);
                if (pos == null) {
                    out.getMessages().add("无持仓，跳过: " + code);
                    continue;
                }
                if (plan.getAssetType() == AssetType.OPTION && !isRightPosition(pos)) {
                    out.getMessages().add("非权利仓，跳过期权卖出: " + code);
                    continue;
                }
                int available = pos.getAvailableQty() == null ? 0 : pos.getAvailableQty();
                if (available <= 0) {
                    out.getMessages().add("可用数量为0，跳过: " + code);
                    continue;
                }
                Target t = findTarget(cfg, code);
                int wanted;
                if (t != null && t.getQty() != null && t.getQty() > 0) {
                    wanted = t.getQty();
                } else {
                    BigDecimal ratio = cfg.getSell() == null || cfg.getSell().getSellRatioPct() == null
                            ? BigDecimal.valueOf(100) : cfg.getSell().getSellRatioPct();
                    wanted = BigDecimal.valueOf(available).multiply(ratio).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).intValue();
                }
                int qty = sellQty(plan.getAssetType(), Math.min(wanted, available));
                if (qty <= 0) {
                    out.getMessages().add("可卖数量不足一手，跳过: " + code);
                    continue;
                }
                BigDecimal price = normalizePrice(plan.getAssetType(), code, t != null && t.getPrice() != null ? t.getPrice() : fixedPrice);
                PlannedOrder o = new PlannedOrder();
                o.setRole("FIXED_SELL");
                o.setFinanceType(FinanceType.NONE);
                o.setSide(Side.SELL);
                o.setCode(code);
                o.setName(pos.getName());
                o.setContractCode(pos.getContractCode());
                o.setEtfCode(pos.getEtfCode());
                o.setEtfName(pos.getEtfName());
                o.setPriceType("FIXED");
                o.setPrice(price);
                o.setQty(qty);
                o.setAvailableQty(BigDecimal.valueOf(available));
                o.setTradeType(plan.getAssetType() == AssetType.OPTION ? "SELL_CLOSE" : "SELL");
                out.getOrders().add(o);
            }
            if (out.getOrders().isEmpty()) out.getMessages().add("没有可执行的卖出持仓");
            return out;
        }

        // BUY fixed targets
        if (cfg.getTargets() == null || cfg.getTargets().isEmpty()) throw new AutoOrderBusinessException("固定价买入缺少目标");
        Account stockAccount = plan.getAssetType() == AssetType.STOCK ? broker.account(AssetType.STOCK) : null;
        BigDecimal remainingRzCash = stockAccount == null || stockAccount.getMarginAvailable() == null
                ? BigDecimal.ZERO : stockAccount.getMarginAvailable();
        BigDecimal remainingZyCash = stockAccount == null || stockAccount.getGuaranteeAvailable() == null
                ? BigDecimal.ZERO : stockAccount.getGuaranteeAvailable();
        for (Target t : cfg.getTargets()) {
            if (t == null || t.getCode() == null) continue;
            BigDecimal price = normalizePrice(plan.getAssetType(), t.getCode(), t.getPrice() != null ? t.getPrice() : fixedPrice);
            Quote q = quote(plan.getAssetType(), plan.getAssetType() == AssetType.OPTION ? t.getCode() : t.getCode());
            checkQuoteAge(plan, q, now);
            int wanted = t.getQty() != null && t.getQty() > 0 ? t.getQty() : qtyByAmount(plan.getAssetType(), t.getAmount(), price);
            if (wanted <= 0) {
                out.getMessages().add("数量计算为0，跳过: " + t.getCode());
                continue;
            }
            if (plan.getAssetType() == AssetType.STOCK) {
                // 多目标时使用剩余保证金/担保资金（按现金扣减，避免不同价格的股数不可比）。
                int rzCap = qtyByCash(remainingRzCash, price);
                int zyCap = qtyByCash(remainingZyCash, price);
                List<PlannedOrder> buys = AutoOrderBuyPlanner.planStockBuy(plan, t.getCode(), t.getName(), wanted, price,
                        rzCap, zyCap, plan.getConfig().getRisk().isQtyOptimize());
                for (PlannedOrder o : buys) {
                    BigDecimal cost = price.multiply(BigDecimal.valueOf(o.getQty()));
                    if (o.getFinanceType() == FinanceType.RZ) remainingRzCash = remainingRzCash.subtract(cost).max(BigDecimal.ZERO);
                    if (o.getFinanceType() == FinanceType.ZY) remainingZyCash = remainingZyCash.subtract(cost).max(BigDecimal.ZERO);
                    out.getOrders().add(o);
                }
            } else {
                String[] etf = resolveEtf(t.getEtfCode(), t.getEtfName(), t.getCode());
                OptionMeta meta = broker.optionMeta(t.getCode());
                if (meta != null && meta.getContractUnit() != null) {
                    // contract unit is fixed by current API; keep default 10000
                }
                PlannedOrder o = new PlannedOrder();
                o.setRole("FIXED_BUY");
                o.setFinanceType(FinanceType.NONE);
                o.setSide(Side.BUY);
                o.setCode(t.getCode());
                o.setName(t.getName() != null ? t.getName() : (meta == null ? null : meta.getName()));
                o.setContractCode(t.getCode());
                o.setEtfCode(etf[0]);
                o.setEtfName(etf[1]);
                o.setPriceType("FIXED");
                o.setPrice(price);
                o.setQty(wanted);
                o.setTradeType("BUY_OPEN");
                out.getOrders().add(o);
            }
        }
        return out;
    }

    private Preview buildQuick(Plan plan, LocalDateTime now) {
        Preview out = new Preview();
        if (plan.getAssetType() != AssetType.OPTION) throw new AutoOrderBusinessException("快捷分档仅支持 ETF 期权");
        QuickTierConfig q = plan.getConfig().getQuick();
        if (q == null || q.getHybh() == null) throw new AutoOrderBusinessException("快捷分档缺少合约");
        Quote quote = quote(AssetType.OPTION, q.getHybh());
        checkQuoteAge(plan, quote, now);
        Position pos = null;
        List<Position> positions = broker.positions(AssetType.OPTION);
        for (Position p : positions) {
            if (q.getHybh().equals(p.getCode())) {
                pos = p;
                break;
            }
        }
        if (plan.getSide() == Side.SELL) {
            if (pos == null || !isRightPosition(pos) || pos.getAvailableQty() == null || pos.getAvailableQty() <= 0) {
                out.getMessages().add("快捷分档卖出无可卖权利仓");
                return out;
            }
        }
        String[] etf = resolveEtf(q.getEtfCode(), q.getEtfName(), q.getHybh());
        q.setEtfCode(etf[0]);
        q.setEtfName(etf[1]);
        List<PlannedOrder> orders = AutoOrderTierPlanner.planOption(plan, quote,
                pos == null || pos.getAvailableQty() == null ? 0 : pos.getAvailableQty(),
                Integer.MAX_VALUE);
        out.getOrders().addAll(orders);
        for (PlannedOrder o : orders) {
            if (o.getEtfCode() == null || o.getEtfCode().isBlank()) {
                o.setEtfCode(etf[0]);
                o.setEtfName(etf[1]);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ grid builder

    public List<PlannedOrder> buildGridOrders(Plan plan, GridConfig g, Side side, int targetQty,
                                              Quote quote, Position position, Account account) {
        if (targetQty <= 0) throw new AutoOrderBusinessException("网格触发数量必须大于 0");
        BigDecimal price = gridPrice(plan.getAssetType(), g, side, quote);
        List<PlannedOrder> out = new ArrayList<>();
        if (plan.getAssetType() == AssetType.STOCK) {
            if (side == Side.BUY) {
                int rzCap = qtyByCash(account == null ? null : account.getMarginAvailable(), price);
                int zyCap = qtyByCash(account == null ? null : account.getGuaranteeAvailable(), price);
                out.addAll(AutoOrderBuyPlanner.planStockBuy(plan, g.getCode(), g.getName(), targetQty, price,
                        rzCap, zyCap, g.isQtyOptimize()));
            } else {
                int available = position == null || position.getAvailableQty() == null ? 0 : position.getAvailableQty();
                int qty = Math.min(targetQty, available);
                if (qty <= 0) throw new AutoOrderBusinessException("网格可卖数量为 0");
                PlannedOrder o = new PlannedOrder();
                o.setRole("GRID_SELL");
                o.setFinanceType(FinanceType.NONE);
                o.setSide(Side.SELL);
                o.setCode(g.getCode());
                o.setName(g.getName());
                o.setPriceType(g.getSellPriceMode());
                o.setPrice(price);
                o.setQty(sellQty(AssetType.STOCK, qty));
                o.setAvailableQty(BigDecimal.valueOf(available));
                o.setTradeType("SELL");
                out.add(o);
            }
        } else {
            String hybh = g.getHybh() == null ? g.getCode() : g.getHybh();
            String[] etf = resolveEtf(g.getEtfCode(), g.getEtfName(), hybh);
            if (side == Side.BUY) {
                int qty = targetQty;
                if (g.isQtyOptimize() && account != null && account.getOptionCash() != null) {
                    int max = qtyByAmount(AssetType.OPTION, account.getOptionCash(), price);
                    qty = Math.min(qty, max);
                    if (qty <= 0) throw new AutoOrderBusinessException("期权网格可用资金不足");
                }
                PlannedOrder o = new PlannedOrder();
                o.setRole("GRID_BUY");
                o.setFinanceType(FinanceType.NONE);
                o.setSide(Side.BUY);
                o.setCode(hybh);
                o.setName(g.getName());
                o.setContractCode(hybh);
                o.setEtfCode(etf[0]);
                o.setEtfName(etf[1]);
                o.setPriceType(g.getBuyPriceMode());
                o.setPrice(price);
                o.setQty(qty);
                o.setTradeType("BUY_OPEN");
                out.add(o);
            } else {
                if (position == null || !isRightPosition(position)) throw new AutoOrderBusinessException("期权网格非权利仓");
                int available = position.getAvailableQty() == null ? 0 : position.getAvailableQty();
                int qty = Math.min(targetQty, available);
                if (qty <= 0) throw new AutoOrderBusinessException("期权网格可卖数量为 0");
                PlannedOrder o = new PlannedOrder();
                o.setRole("GRID_SELL");
                o.setFinanceType(FinanceType.NONE);
                o.setSide(Side.SELL);
                o.setCode(hybh);
                o.setName(g.getName());
                o.setContractCode(hybh);
                o.setEtfCode(etf[0]);
                o.setEtfName(etf[1]);
                o.setPriceType(g.getSellPriceMode());
                o.setPrice(price);
                o.setQty(qty);
                o.setAvailableQty(BigDecimal.valueOf(available));
                o.setTradeType("SELL_CLOSE");
                out.add(o);
            }
        }
        return out;
    }

    private BigDecimal gridPrice(AssetType assetType, GridConfig g, Side side, Quote quote) {
        if (quote == null) throw new AutoOrderBusinessException("网格行情为空");
        String mode = side == Side.SELL ? g.getSellPriceMode() : g.getBuyPriceMode();
        BigDecimal price;
        if (mode == null) mode = side == Side.SELL ? "BID5" : "ASK5";
        switch (mode.toUpperCase()) {
            case "BID5", "SELL_BID5" -> price = quote.getBid5();
            case "ASK5", "BUY_ASK5" -> price = quote.getAsk5();
            case "BID1" -> price = quote.getBid1();
            case "ASK1" -> price = quote.getAsk1();
            case "PREV_CLOSE" -> price = quote.getPrevClose();
            case "LAST", "MARKET" -> price = quote.getLast();
            default -> price = quote.getLast();
        }
        if (price == null || price.signum() <= 0) price = quote.getLast();
        if (price == null || price.signum() <= 0) throw new AutoOrderBusinessException("网格委托价格不可用");
        return normalizePrice(assetType, g.getCode(), price);
    }

    // ------------------------------------------------------------------ execution

    /**
     * 执行一个已经持久化的 job。orders 为 null 时按计划重新构建。
     */
    public Job executeJob(Job job, Plan plan, LocalDateTime now, List<PlannedOrder> prebuilt) {
        if (job == null || plan == null) throw new AutoOrderBusinessException("job/plan 不能为空");
        job.setStatus(JobStatus.PREPARING);
        job.setStartedAt(now);
        job.setErrorMessage(null);
        repo.updateJob(job);
        repo.addEvent(plan.getId(), job.getId(), "PREPARING", now, "开始执行", null);

        List<PlannedOrder> orders;
        try {
            if (prebuilt != null) {
                orders = prebuilt;
            } else {
                Preview preview = buildScheduled(plan, now);
                orders = preview.getOrders();
                if (orders == null || orders.isEmpty()) {
                    finishSkipped(job, plan, now, preview.getMessages().isEmpty() ? "无可用订单" : String.join("; ", preview.getMessages()));
                    return job;
                }
            }
        } catch (Exception e) {
            finishFailed(job, plan, now, "生成订单失败: " + e.getMessage(), true);
            return job;
        }

        if (orders == null || orders.isEmpty()) {
            finishSkipped(job, plan, now, "无可用订单");
            return job;
        }

        if (plan.getMode() == Mode.LIVE && !liveEnabled) {
            finishSkipped(job, plan, now, "LIVE 自动下单未开启");
            return job;
        }
        Control control = repo.getControl();
        if (control.isKillSwitch()) {
            finishSkipped(job, plan, now, "全局 Kill Switch 开启，禁止下单");
            return job;
        }

        try {
            validateRisk(plan, orders, now);
        } catch (Exception e) {
            finishFailed(job, plan, now, "风控拦截: " + e.getMessage(), false);
            return job;
        }

        int targetQty = 0;
        for (PlannedOrder o : orders) targetQty += o.getQty() == null ? 0 : o.getQty();
        job.setTargetQty(targetQty);

        List<JobItem> items = new ArrayList<>();
        int index = 0;
        for (PlannedOrder o : orders) {
            JobItem x = toItem(job, plan, o, index++);
            items.add(x);
        }

        if (plan.getMode() == Mode.DRY_RUN) {
            for (JobItem x : items) {
                x.setOrderId("DRY-" + job.getId() + "-" + x.getItemIndex());
                x.setStatus(ItemStatus.VERIFIED);
                x.setSubmittedAt(now);
                x.setVerifiedAt(now);
                x.setFilledQty(0);
                x.setRawResponse("{\"dryRun\":true}");
                repo.addItem(x);
            }
            job.setSubmittedQty(targetQty);
            job.setStatus(JobStatus.COMPLETED);
            job.setFinishedAt(now);
            repo.updateJob(job);
            repo.addEvent(plan.getId(), job.getId(), "DRY_RUN_COMPLETED", now,
                    "DRY_RUN 预演完成", "orders=" + items.size());
            planService.recordJobSuccess(plan);
            return job;
        }

        for (JobItem x : items) repo.addItem(x);

        boolean buyStopped = false;
        boolean allVerified = true;
        boolean anyVerified = false;
        for (JobItem x : items) {
            if (buyStopped) {
                x.setStatus(ItemStatus.SKIPPED);
                x.setErrorMessage("前序买入子订单失败，停止后续买入");
                repo.updateItem(x);
                allVerified = false;
                continue;
            }
            if (repo.getControl().isKillSwitch()) {
                x.setStatus(ItemStatus.SKIPPED);
                x.setErrorMessage("全局 Kill Switch 开启");
                repo.updateItem(x);
                allVerified = false;
                continue;
            }
            x.setStatus(ItemStatus.SUBMITTING);
            x.setSubmittedAt(now);
            repo.updateItem(x);
            repo.addEvent(plan.getId(), job.getId(), "SUBMITTING", now, "提交订单: " + x.getCode(), null);
            try {
                String orderId = broker.submit(plan, plannedFromItem(x));
                x.setOrderId(orderId);
                x.setStatus(ItemStatus.SUBMITTED_UNVERIFIED);
                repo.updateItem(x);
                repo.addEvent(plan.getId(), job.getId(), "SUBMITTED", now, "已提交，开始当日委托核对: " + x.getCode(), "orderId=" + orderId);
            } catch (Exception e) {
                x.setStatus(ItemStatus.UNKNOWN);
                x.setErrorMessage("下单异常/结果不明，禁止自动重试: " + e.getMessage());
                repo.updateItem(x);
                repo.addEvent(plan.getId(), job.getId(), "ORDER_UNKNOWN", now, "下单结果不明: " + x.getCode(), e.getMessage());
                allVerified = false;
                if (x.getSide() == Side.BUY) buyStopped = true;
                continue;
            }

            BrokerOrder matched = verify(x, plan, now);
            if (matched == null) {
                x.setStatus(ItemStatus.UNKNOWN);
                x.setErrorMessage("当日委托列表核对不到该委托");
                repo.updateItem(x);
                repo.addEvent(plan.getId(), job.getId(), "VERIFY_FAILED", now, "核对失败: " + x.getCode(), "orderId=" + x.getOrderId());
                allVerified = false;
                if (x.getSide() == Side.BUY) buyStopped = true;
                continue;
            }
            if (AutoOrderOrderVerifier.rejected(matched.getStatus())) {
                x.setStatus(ItemStatus.REJECTED);
                x.setErrorMessage("券商委托被拒绝: " + matched.getStatus());
                repo.updateItem(x);
                repo.addEvent(plan.getId(), job.getId(), "ORDER_REJECTED", now, "券商拒绝: " + x.getCode(), matched.getStatus());
                allVerified = false;
                if (x.getSide() == Side.BUY) buyStopped = true;
                continue;
            }
            if (!AutoOrderOrderVerifier.accepted(matched.getStatus())) {
                x.setStatus(ItemStatus.UNKNOWN);
                x.setErrorMessage("委托存在但状态尚未确认成功: " + matched.getStatus());
                repo.updateItem(x);
                repo.addEvent(plan.getId(), job.getId(), "VERIFY_PENDING", now, "委托状态未确认: " + x.getCode(), matched.getStatus());
                allVerified = false;
                if (x.getSide() == Side.BUY) buyStopped = true;
                continue;
            }
            x.setStatus(ItemStatus.VERIFIED);
            x.setVerifiedAt(now);
            x.setFilledQty(matched.getFilledQty() == null ? 0 : matched.getFilledQty());
            x.setRawResponse(JSON.toJSONString(matched));
            repo.updateItem(x);
            anyVerified = true;
            repo.addEvent(plan.getId(), job.getId(), "VERIFIED", now, "当日委托核对成功: " + x.getCode(),
                    "orderId=" + x.getOrderId() + ", status=" + matched.getStatus());
        }

        int submitted = 0;
        for (JobItem x : items) {
            if (x.getStatus() == ItemStatus.VERIFIED) submitted += x.getQty() == null ? 0 : x.getQty();
        }
        job.setSubmittedQty(submitted);
        job.setFinishedAt(now);
        if (allVerified) {
            job.setStatus(JobStatus.COMPLETED);
            planService.recordJobSuccess(plan);
            repo.addEvent(plan.getId(), job.getId(), "COMPLETED", now, "全部订单提交并核对成功", null);
        } else if (anyVerified) {
            job.setStatus(JobStatus.PARTIAL_FAILED);
            job.setErrorMessage("部分订单未成功提交/核对");
            planService.recordJobFailure(plan, job.getErrorMessage());
            repo.addEvent(plan.getId(), job.getId(), "PARTIAL_FAILED", now, "部分订单失败", job.getErrorMessage());
        } else {
            job.setStatus(JobStatus.FAILED);
            job.setErrorMessage("全部订单未成功提交/核对");
            planService.recordJobFailure(plan, job.getErrorMessage());
            repo.addEvent(plan.getId(), job.getId(), "FAILED", now, "订单失败", job.getErrorMessage());
        }
        repo.updateJob(job);
        return job;
    }

    private BrokerOrder verify(JobItem item, Plan plan, LocalDateTime now) {
        for (int i = 0; i < verifyAttempts; i++) {
            try {
                List<BrokerOrder> orders = broker.todayOrders(plan.getAssetType());
                BrokerOrder matched = AutoOrderOrderVerifier.find(orders, item, now);
                if (matched != null) return matched;
            } catch (Exception e) {
                log.warn("查询当日委托失败（{}）: {}", plan.getAssetType(), e.getMessage());
            }
            if (i < verifyAttempts - 1 && verifyDelayMs > 0) {
                try {
                    Thread.sleep(verifyDelayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
        }
        return null;
    }

    private PlannedOrder plannedFromItem(JobItem x) {
        PlannedOrder o = new PlannedOrder();
        o.setRole(x.getRole());
        o.setFinanceType(x.getFinanceType());
        o.setSide(x.getSide());
        o.setCode(x.getCode());
        o.setName(x.getName());
        o.setContractCode(x.getContractCode());
        o.setEtfCode(x.getEtfCode());
        o.setEtfName(x.getEtfName());
        o.setPriceType(x.getPriceType());
        o.setPrice(x.getPrice());
        o.setQty(x.getQty());
        o.setAvailableQty(x.getAvailableQty());
        o.setTradeType(x.getTradeType());
        return o;
    }

    /**
     * 手动 DRY_RUN 执行（不真实下单）。网格条件单不通过此入口，避免绕过监控窗口。
     */
    public Job runNow(Plan plan, LocalDateTime now) {
        if (plan == null) throw new AutoOrderBusinessException("计划为空");
        if (plan.getMode() != Mode.DRY_RUN) throw new AutoOrderBusinessException("仅 DRY_RUN 计划允许手动执行");
        if (plan.getOrderMethod() == OrderMethod.GRID) throw new AutoOrderBusinessException("网格计划请使用预演，不支持手动 run-now");
        String occurrence = "MANUAL-" + plan.getId() + "-" + now.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"));
        if (repo.findJobByOccurrence(occurrence) != null) throw new AutoOrderBusinessException("重复的手动执行请求");
        Job j = new Job();
        j.setPlanId(plan.getId()); j.setPlanName(plan.getName()); j.setOccurrenceKey(occurrence);
        j.setAssetType(plan.getAssetType()); j.setSide(plan.getSide()); j.setOrderMethod(plan.getOrderMethod());
        j.setMode(plan.getMode()); j.setStatus(JobStatus.PLANNED); j.setTriggerType(TriggerType.MANUAL);
        j.setScheduledAt(now); j.setExecuteAt(now); j.setSubmittedQty(0);
        j.setCreatedAt(now); j.setUpdatedAt(now);
        long id = repo.createJob(j); j.setId(id);
        repo.addEvent(plan.getId(), id, "MANUAL_RUN", now, "手动 DRY_RUN 执行", null);
        return executeJob(j, plan, now, null);
    }

    // ------------------------------------------------------------------ risk/helpers

    private void validateRisk(Plan plan, List<PlannedOrder> orders, LocalDateTime now) {
        RiskConfig risk = plan.getConfig().getRisk();
        if (risk == null) return;
        int maxPerJob = risk.getMaxOrdersPerJob() == null ? 100 : risk.getMaxOrdersPerJob();
        if (orders.size() > maxPerJob) throw new AutoOrderBusinessException("本次订单数 " + orders.size() + " 超过单 job 上限 " + maxPerJob);
        int maxPerDay = risk.getMaxOrdersPerDay() == null ? 500 : risk.getMaxOrdersPerDay();
        int todayCount = repo.countItemsToday(plan.getId(), now.toLocalDate());
        if (todayCount + orders.size() > maxPerDay) {
            throw new AutoOrderBusinessException("当日报单数 " + (todayCount + orders.size()) + " 超过上限 " + maxPerDay);
        }
        BigDecimal totalBuy = BigDecimal.ZERO;
        for (PlannedOrder o : orders) {
            BigDecimal amount = orderAmount(plan.getAssetType(), o.getPrice(), o.getQty());
            if (risk.getMaxSingleOrderAmount() != null && amount.compareTo(risk.getMaxSingleOrderAmount()) > 0) {
                throw new AutoOrderBusinessException("单笔金额 " + amount + " 超过上限 " + risk.getMaxSingleOrderAmount());
            }
            if (o.getSide() == Side.BUY) totalBuy = totalBuy.add(amount);
        }
        if (risk.getMaxBuyAmount() != null && totalBuy.compareTo(risk.getMaxBuyAmount()) > 0) {
            throw new AutoOrderBusinessException("本次买入金额 " + totalBuy + " 超过上限 " + risk.getMaxBuyAmount());
        }
    }

    private JobItem toItem(Job job, Plan plan, PlannedOrder o, int index) {
        JobItem x = new JobItem();
        x.setJobId(job.getId());
        x.setPlanId(job.getPlanId());
        x.setItemIndex(index);
        x.setRole(o.getRole());
        x.setFinanceType(o.getFinanceType() == null ? FinanceType.NONE : o.getFinanceType());
        x.setAssetType(plan.getAssetType());
        x.setSide(o.getSide());
        x.setOrderMethod(plan.getOrderMethod());
        x.setCode(o.getCode());
        x.setName(o.getName());
        x.setContractCode(o.getContractCode());
        x.setEtfCode(o.getEtfCode());
        x.setEtfName(o.getEtfName());
        x.setTradeType(o.getTradeType());
        x.setPriceType(o.getPriceType());
        x.setPrice(o.getPrice());
        x.setQty(o.getQty());
        x.setAvailableQty(o.getAvailableQty());
        x.setStatus(ItemStatus.PENDING);
        x.setFilledQty(0);
        x.setRawRequest(JSON.toJSONString(o));
        x.setCreatedAt(LocalDateTime.now());
        x.setUpdatedAt(LocalDateTime.now());
        return x;
    }

    public void finishSkipped(Job job, Plan plan, LocalDateTime now, String reason) {
        job.setStatus(JobStatus.SKIPPED);
        job.setErrorMessage(reason);
        job.setFinishedAt(now);
        repo.updateJob(job);
        repo.addEvent(plan.getId(), job.getId(), "SKIPPED", now, reason, null);
    }

    public void finishFailed(Job job, Plan plan, LocalDateTime now, String error, boolean pauseOnFailure) {
        job.setStatus(JobStatus.FAILED);
        job.setErrorMessage(error);
        job.setFinishedAt(now);
        repo.updateJob(job);
        repo.addEvent(plan.getId(), job.getId(), "FAILED", now, error, null);
        if (pauseOnFailure) {
            planService.recordJobFailure(plan, error);
        } else {
            planService.recordJobFailure(plan, error);
        }
    }

    private void checkQuoteAge(Plan plan, Quote q, LocalDateTime now) {
        if (q == null || q.getTime() == null) return;
        long max = plan.getConfig().getRisk() == null || plan.getConfig().getRisk().getMinQuoteAgeMs() == null
                ? 60000L : plan.getConfig().getRisk().getMinQuoteAgeMs();
        long age = java.time.Duration.between(q.getTime(), now).toMillis();
        if (age > max || age < -max) {
            throw new AutoOrderBusinessException("行情已过期: " + q.getCode() + " ageMs=" + age);
        }
    }

    private static boolean isRightPosition(Position p) {
        return p != null && p.getPositionSide() != null && p.getPositionSide().contains("权利");
    }

    private static Target findTarget(PlanConfig cfg, String code) {
        if (cfg.getTargets() == null) return null;
        for (Target t : cfg.getTargets()) if (t != null && code.equals(t.getCode())) return t;
        return null;
    }

    private String[] resolveEtf(String etfCode, String etfName, String hybh) {
        String c = etfCode;
        String n = etfName;
        if (c == null || c.isBlank()) {
            OptionMeta m = broker.optionMeta(hybh);
            if (m != null) {
                c = m.getEtfCode();
                n = n == null || n.isBlank() ? m.getEtfName() : n;
            }
        }
        if (c == null || c.isBlank()) throw new AutoOrderBusinessException("无法解析期权标的 ETF 代码: " + hybh);
        return new String[]{c, n == null ? "" : n};
    }

    private static int qtyByCash(BigDecimal cash, BigDecimal price) {
        if (cash == null || price == null || price.signum() <= 0) return 0;
        return cash.divide(price, 0, RoundingMode.DOWN).intValue() / 100 * 100;
    }

    private static int qtyByAmount(AssetType type, BigDecimal amount, BigDecimal price) {
        if (amount == null || amount.signum() <= 0 || price == null || price.signum() <= 0) return 0;
        BigDecimal unit = type == AssetType.OPTION ? price.multiply(BigDecimal.valueOf(10000)) : price.multiply(BigDecimal.valueOf(100));
        return amount.divide(unit, 0, RoundingMode.DOWN).intValue();
    }

    private static int sellQty(AssetType type, int qty) {
        if (qty <= 0) return 0;
        return type == AssetType.STOCK ? qty / 100 * 100 : qty;
    }

    private static BigDecimal orderAmount(AssetType type, BigDecimal price, Integer qty) {
        if (price == null || qty == null) return BigDecimal.ZERO;
        BigDecimal unit = type == AssetType.OPTION ? BigDecimal.valueOf(10000) : BigDecimal.ONE;
        return price.multiply(BigDecimal.valueOf(qty)).multiply(unit);
    }

    private static BigDecimal normalizePrice(AssetType type, String code, BigDecimal price) {
        if (price == null) throw new AutoOrderBusinessException("价格为空");
        int scale = type == AssetType.OPTION ? 4 : StockUtil.priceScale(code);
        return price.setScale(scale, RoundingMode.HALF_UP);
    }
}
