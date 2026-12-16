package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.GridConfig;
import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.GridState;
import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.Quote;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.Side;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * 网格纯计算：价格区间休眠/恢复、持仓区间、倍数委托、基准价推进。
 *
 * 触发只推进基准价；是否提交成功由执行器决定。基准价默认推进到本次触发的网格价
 * （不是触发时市场价），与价格区间和倍数委托保持一致。
 */
public final class AutoOrderGridCalculator {

    private AutoOrderGridCalculator() {
    }

    public static Decision evaluate(GridConfig cfg, GridState state, Quote quote,
                                    int holdingQty, int availableQty,
                                    int pendingBuyQty, int pendingSellQty) {
        if (cfg == null || state == null || quote == null || quote.getLast() == null) {
            return Decision.none("缺少网格配置/状态/行情");
        }
        BigDecimal price = quote.getLast();
        if (price.signum() <= 0) return Decision.none("行情价格无效");
        BigDecimal baseline = state.getBaseline();
        if (baseline == null || baseline.signum() <= 0) return Decision.none("网格基准价不可用");

        // 价格区间：超出上/下限时对应方向休眠；回到最新基准价解除。
        if (cfg.getPriceMax() != null && price.compareTo(cfg.getPriceMax()) > 0) {
            state.setSleepPriceHigh(true);
        }
        if (cfg.getPriceMin() != null && price.compareTo(cfg.getPriceMin()) < 0) {
            state.setSleepPriceLow(true);
        }
        if (price.compareTo(baseline) <= 0) {
            state.setSleepPriceHigh(false);
        }
        if (price.compareTo(baseline) >= 0) {
            state.setSleepPriceLow(false);
        }

        // 持仓区间：包含当前未成交/在途委托。
        if (cfg.getPositionMax() != null) {
            state.setSleepPositionMax(holdingQty + pendingBuyQty >= cfg.getPositionMax());
        } else {
            state.setSleepPositionMax(false);
        }
        if (cfg.getPositionMin() != null) {
            state.setSleepPositionMin(holdingQty - pendingSellQty <= cfg.getPositionMin());
        } else {
            state.setSleepPositionMin(false);
        }

        BigDecimal upPct = cfg.getUpPct();
        BigDecimal downPct = cfg.getDownPct();
        if (upPct == null || upPct.signum() <= 0 || downPct == null || downPct.signum() <= 0) {
            return Decision.none("网格涨跌幅度必须大于 0");
        }
        BigDecimal upStep = baseline.multiply(upPct).divide(BigDecimal.valueOf(100), 12, RoundingMode.HALF_UP);
        BigDecimal downStep = baseline.multiply(downPct).divide(BigDecimal.valueOf(100), 12, RoundingMode.HALF_UP);
        BigDecimal sellLevel = baseline.add(upStep);
        BigDecimal buyLevel = baseline.subtract(downStep);

        int maxCross = cfg.getMaxGridsPerTrigger() == null ? 1 : Math.max(1, cfg.getMaxGridsPerTrigger());

        // 卖出触发：只有在卖出方向未休眠、持仓区间允许时。
        if (price.compareTo(sellLevel) >= 0 && !state.isSleepPriceHigh() && !state.isSleepPositionMin()) {
            int n = Math.max(1, price.subtract(baseline).divide(upStep, 0, RoundingMode.FLOOR).intValue());
            n = Math.min(n, maxCross);
            int qty = cfg.getSellQty() == null ? 0 : cfg.getSellQty() * (cfg.isMultiplierEnabled() ? n : 1);
            if (qty <= 0) return Decision.none("卖出数量配置无效");
            if (qty > availableQty) {
                if (!cfg.isQtyOptimize()) {
                    return Decision.none("可卖数量不足：计划 " + qty + "，可用 " + availableQty);
                }
                qty = availableQty;
            }
            if (cfg.getPositionMin() != null
                    && holdingQty - pendingSellQty - qty < cfg.getPositionMin()) {
                state.setSleepPositionMin(true);
                return Decision.none("最小持仓限制：跳过本次卖出");
            }
            if (qty <= 0) return Decision.none("可卖数量为 0");
            BigDecimal newBaseline = baseline.add(upStep.multiply(BigDecimal.valueOf(n)))
                    .setScale(8, RoundingMode.HALF_UP);
            return new Decision(true, Side.SELL, qty, n, newBaseline, null);
        }

        // 买入触发。
        if (price.compareTo(buyLevel) <= 0 && !state.isSleepPriceLow() && !state.isSleepPositionMax()) {
            int n = Math.max(1, baseline.subtract(price).divide(downStep, 0, RoundingMode.FLOOR).intValue());
            n = Math.min(n, maxCross);
            int qty = cfg.getBuyQty() == null ? 0 : cfg.getBuyQty() * (cfg.isMultiplierEnabled() ? n : 1);
            if (qty <= 0) return Decision.none("买入数量配置无效");
            if (cfg.getPositionMax() != null && holdingQty + pendingBuyQty + qty > cfg.getPositionMax()) {
                state.setSleepPositionMax(true);
                return Decision.none("最大持仓限制：跳过本次买入");
            }
            BigDecimal newBaseline = baseline.subtract(downStep.multiply(BigDecimal.valueOf(n)))
                    .setScale(8, RoundingMode.HALF_UP);
            if (newBaseline.signum() <= 0) return Decision.none("新基准价无效");
            return new Decision(true, Side.BUY, qty, n, newBaseline, null);
        }

        return Decision.none("未达到触发条件");
    }

    public static final class Decision {
        public final boolean triggered;
        public final Side side;
        public final Integer qty;
        public final Integer gridsCrossed;
        public final BigDecimal newBaseline;
        public final String reason;

        public Decision(boolean triggered, Side side, Integer qty, Integer gridsCrossed,
                        BigDecimal newBaseline, String reason) {
            this.triggered = triggered;
            this.side = side;
            this.qty = qty;
            this.gridsCrossed = gridsCrossed;
            this.newBaseline = newBaseline;
            this.reason = reason;
        }

        public static Decision none(String reason) {
            return new Decision(false, null, null, null, null, reason);
        }
    }
}
