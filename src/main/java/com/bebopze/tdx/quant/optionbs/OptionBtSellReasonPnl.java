package com.bebopze.tdx.quant.optionbs;

import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsSellReasonContributionDTO;
import com.bebopze.tdx.quant.dal.entity.ObtTradeDO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


/**
 * 期权 BS 回测 - 卖出原因已实现盈亏归因。
 *
 * <p>回测引擎在每次卖出时按“当前持仓移动加权平均成本 + 卖出费用”确认已实现盈亏；
 * 但清仓记录只保存最终完全平仓那一次的原因，不能把一次持仓周期内所有分批卖出的收益
 * 都归到最后一个卖出原因。本类从完整买卖流水重建每个 (合约, 周期) 的移动平均成本，
 * 逐笔计算卖出已实现盈亏，再按本次卖出的真实原因汇总。</p>
 *
 * <p>日期筛选只影响最终纳入统计的卖出笔；成本重建始终使用目标任务全量流水，避免区间起点
 * 之前已经建仓的持仓成本缺失。</p>
 *
 * @author bebopze
 * @date 2027-01-02
 */
public final class OptionBtSellReasonPnl {


    private OptionBtSellReasonPnl() {
    }


    public static List<OptionBsSellReasonContributionDTO> aggregate(List<ObtTradeDO> source,
                                                                    LocalDate from,
                                                                    LocalDate to) {
        Map<ReasonKey, ReasonPnl> reasons = new LinkedHashMap<>();
        for (SellPnl sell : sellPnls(source)) {
            if (!inRange(sell.tradeDate, from, to)) continue;
            ReasonKey reasonKey = new ReasonKey(sell.reasonCode, sell.reasonDesc);
            ReasonPnl rp = reasons.computeIfAbsent(reasonKey, k -> new ReasonPnl());
            rp.pnl += sell.pnl;
            rp.cnt++;
        }

        double totalPnl = reasons.values().stream().mapToDouble(x -> x.pnl).sum();
        List<ReasonRow> rows = new ArrayList<>();
        reasons.forEach((key, value) -> rows.add(new ReasonRow(key, value.pnl, value.cnt)));
        rows.sort(Comparator.comparingDouble(ReasonRow::pnl).reversed()
                            .thenComparing(ReasonRow::cnt, Comparator.reverseOrder())
                            .thenComparing(x -> x.key.code, Comparator.nullsLast(Comparator.naturalOrder())));

        List<OptionBsSellReasonContributionDTO> out = new ArrayList<>(rows.size());
        for (ReasonRow row : rows) {
            OptionBsSellReasonContributionDTO dto = new OptionBsSellReasonContributionDTO();
            dto.setReasonCode(row.key.code);
            dto.setReasonDesc(row.key.desc);
            dto.setPnl(BigDecimal.valueOf(row.pnl).setScale(2, RoundingMode.HALF_UP));
            dto.setCnt(row.cnt);
            dto.setContributionPct(totalPnl == 0 ? null
                                           : BigDecimal.valueOf(row.pnl / totalPnl * 100)
                                                       .setScale(4, RoundingMode.HALF_UP));
            out.add(dto);
        }
        return out;
    }


    /**
     * 从完整买卖流水重建每个 (合约, 周期) 的移动平均成本，并逐笔返回全部卖出的已实现盈亏。
     * 日期范围由调用方决定（卖出原因统计含首日，阶段盈亏统计通常不含首日）。
     */
    static List<SellPnl> sellPnls(List<ObtTradeDO> source) {
        List<SellPnl> sells = new ArrayList<>();
        List<ObtTradeDO> trades = new ArrayList<>();
        if (source != null) {
            for (ObtTradeDO t : source) {
                if (t != null) trades.add(t);
            }
        }
        if (trades.isEmpty()) return sells;

        trades.sort(Comparator.comparing(ObtTradeDO::getTradeDate, Comparator.nullsLast(Comparator.naturalOrder()))
                              .thenComparing(ObtTradeDO::getSeq, Comparator.nullsLast(Comparator.naturalOrder()))
                              .thenComparing(ObtTradeDO::getId, Comparator.nullsLast(Comparator.naturalOrder())));

        Map<PositionKey, PositionState> positions = new HashMap<>();
        for (ObtTradeDO t : trades) {
            int type = t.getTradeType() == null ? 0 : t.getTradeType();
            long qty = t.getQty() == null ? 0 : t.getQty();
            if (qty <= 0 || (type != 1 && type != 2)) continue;

            double price = t.getPrice() == null ? 0 : t.getPrice().doubleValue();
            double fee = t.getFee() == null ? 0 : t.getFee().doubleValue();
            int cycleId = t.getCycleId() == null ? 0 : t.getCycleId();
            PositionKey key = new PositionKey(t.getOptionCode(), cycleId);

            if (type == 1) {
                PositionState state = positions.get(key);
                if (state == null) {
                    state = new PositionState();
                    state.multiplier = multiplier(t, qty, price);
                }
                double totalCost = state.avgCost * state.qty + price * qty;
                state.qty += qty;
                state.avgCost = state.qty == 0 ? 0 : totalCost / state.qty;
                positions.put(key, state);
                continue;
            }

            PositionState state = positions.get(key);
            if (state == null || state.qty <= 0) {
                throw new IllegalStateException("卖出流水缺少对应买入持仓：tradeId=" + t.getId()
                                                        + "，optionCode=" + t.getOptionCode()
                                                        + "，cycleId=" + cycleId
                                                        + "，tradeDate=" + t.getTradeDate());
            }

            long soldQty = Math.min(qty, state.qty);
            double realizedPnl = (price - state.avgCost) * soldQty * state.multiplier - fee;
            state.qty -= soldQty;
            if (state.qty <= 0) positions.remove(key);

            String reasonCode = t.getReasonCode() == null || t.getReasonCode().isBlank()
                    ? "UNKNOWN" : t.getReasonCode();
            String reasonDesc = t.getReasonDesc() == null || t.getReasonDesc().isBlank()
                    ? reasonCode : t.getReasonDesc();
            sells.add(new SellPnl(t.getTradeDate(), t.getUnderlyingCode(), t.getCallPutType(),
                                  reasonCode, reasonDesc, realizedPnl, soldQty));
        }
        return sells;
    }


    private static int multiplier(ObtTradeDO t, long qty, double price) {
        if (t.getMultiplier() != null && t.getMultiplier() > 0) return t.getMultiplier();

        Double amount = t.getAmount() == null ? null : t.getAmount().doubleValue();
        if (amount != null && qty > 0 && price > 0) {
            long derived = Math.round(amount / (price * qty));
            if (derived > 0) return (int) derived;
        }

        throw new IllegalStateException("买入流水缺少有效合约乘数：tradeId=" + t.getId() + "，optionCode=" + t.getOptionCode());
    }


    private static boolean inRange(LocalDate date, LocalDate from, LocalDate to) {
        if (from == null && to == null) return true;
        if (date == null) return false;
        return (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to));
    }


    private record PositionKey(String optionCode, int cycleId) {
    }


    private record ReasonKey(String code, String desc) {
    }


    private static final class PositionState {
        long qty;
        double avgCost;
        int multiplier;
    }


    private static final class ReasonPnl {
        double pnl;
        long cnt;
    }


    private record ReasonRow(ReasonKey key, double pnl, long cnt) {
    }


    /**
     * 一笔卖出流水的已实现盈亏（已扣卖出费用）
     */
    record SellPnl(LocalDate tradeDate, String underlyingCode, String callPutType,
                   String reasonCode, String reasonDesc, double pnl, long qty) {
    }


}