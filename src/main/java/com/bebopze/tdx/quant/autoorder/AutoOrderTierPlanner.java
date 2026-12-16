package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.Plan;
import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.PlannedOrder;
import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.Quote;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.AssetType;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.Side;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 快捷分档算法（期权）。沿用 /quick/quickOption 的档位价格/金额口径，
 * 但返回每档 PlannedOrder，由自动执行器逐档 bs 并核对。
 */
public final class AutoOrderTierPlanner {

    public static final BigDecimal CONTRACT_UNIT = BigDecimal.valueOf(10000);

    private AutoOrderTierPlanner() {
    }

    public static List<PlannedOrder> planOption(Plan plan, Quote quote, int availableSellQty, int maxBuyQty) {
        if (plan.getAssetType() != AssetType.OPTION) {
            throw new AutoOrderBusinessException("快捷分档仅支持 ETF 期权");
        }
        if (quote == null) throw new AutoOrderBusinessException("期权行情为空");
        var c = plan.getConfig().getQuick();
        if (c == null || c.getRangeTotal() == null || c.getRangeTotal() <= 0) {
            throw new AutoOrderBusinessException("快捷分档档数必须大于 0");
        }
        if (c.getAmount() == null || c.getAmount().signum() <= 0) {
            throw new AutoOrderBusinessException("每档金额必须大于 0");
        }
        if (c.getPriceRangePct() == null || c.getPriceRangePct().signum() <= 0) {
            throw new AutoOrderBusinessException("价格间隔必须大于 0");
        }
        int baseType = c.getBasePriceType() == null ? 1 : c.getBasePriceType();
        BigDecimal basePrice;
        if (baseType == 1) {
            basePrice = quote.getPrevClose();
        } else {
            basePrice = quote.getBid1() != null ? quote.getBid1() : quote.getBid5();
        }
        if (basePrice == null || basePrice.signum() <= 0) {
            throw new AutoOrderBusinessException("快捷分档基准价格不可用");
        }
        Side side = plan.getSide();
        String tradeType = c.getOptionTradeType() == null ? (side == Side.SELL ? "SELL_CLOSE" : "BUY_OPEN")
                : c.getOptionTradeType().name();
        // 现有 quickOption 规则：SELL_CLOSE 正向加价，其余（含 BUY_OPEN）反向降价。
        int sign = "SELL_CLOSE".equals(tradeType) ? 1 : -1;
        BigDecimal price = basePrice;
        int remaining = side == Side.SELL ? Math.max(0, availableSellQty) : Math.max(0, maxBuyQty);
        List<PlannedOrder> out = new ArrayList<>();
        for (int i = 0; i < c.getRangeTotal(); i++) {
            if (i > 0) {
                BigDecimal factor = BigDecimal.ONE.add(BigDecimal.valueOf(sign)
                        .multiply(c.getPriceRangePct()).divide(BigDecimal.valueOf(100), 12, RoundingMode.HALF_UP));
                price = price.multiply(factor);
            }
            if (i == 0 && !c.isIncludeFirstLevel()) continue;
            price = price.setScale(4, RoundingMode.HALF_UP);
            if (price.signum() <= 0) continue;
            int qty = c.getAmount().divide(price.multiply(CONTRACT_UNIT), 0, RoundingMode.DOWN).intValue();
            if (qty <= 0) continue;
            if (side == Side.SELL) {
                qty = Math.min(qty, remaining);
                if (qty <= 0) break;
                remaining -= qty;
            }
            if (remaining <= 0 && side == Side.SELL) {
                if (qty <= 0) break;
            }
            PlannedOrder p = new PlannedOrder();
            p.setRole("TIER_" + (i + 1));
            p.setFinanceType(AutoOrderEnums.FinanceType.NONE);
            p.setSide(side);
            p.setCode(c.getHybh());
            p.setName(quote.getName());
            p.setContractCode(c.getHybh());
            p.setEtfCode(c.getEtfCode());
            p.setEtfName(c.getEtfName());
            p.setPriceType("LMT");
            p.setPrice(price);
            p.setQty(qty);
            p.setAvailableQty(BigDecimal.valueOf(availableSellQty));
            p.setTradeType(tradeType);
            p.setTierIndex(i + 1);
            out.add(p);
            if (side == Side.SELL && remaining <= 0) break;
        }
        if (out.isEmpty()) {
            throw new AutoOrderBusinessException("快捷分档未生成任何可用档位（每档金额不足 1 张或持仓不足）");
        }
        return out;
    }
}
