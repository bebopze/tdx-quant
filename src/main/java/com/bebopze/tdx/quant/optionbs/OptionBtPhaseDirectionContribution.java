package com.bebopze.tdx.quant.optionbs;

import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPhaseDirectionContributionDTO;
import com.bebopze.tdx.quant.dal.entity.ObtTradeDO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


/**
 * 期权 BS 回测 - 阶段方向盈亏拆分。
 *
 * <p>阶段起点信号方向为“本轮买入”方向；相反方向的期初持仓为“上轮结转”。</p>
 * <ul>
 *     <li>底→顶阶段：本轮=认购，上轮结转=认沽；</li>
 *     <li>顶→底阶段：本轮=认沽，上轮结转=认购。</li>
 * </ul>
 *
 * <p>每个方向的阶段盈亏均按阶段权益口径计算：</p>
 * <pre>
 * 区间卖出已实现盈亏（&gt;from 且 &lt;=to）
 * + 期末未实现盈亏 - 期初未实现盈亏
 * - 区间买入费用（&gt;from 且 &lt;=to）
 * </pre>
 * <p>两个方向之和等于阶段总盈亏；阶段结束日若恰逢下一信号，新开反向仓位的当日买入费用
 * 按“阶段端点包含下一信号日”的既有口径计入该方向，不改变阶段总盈亏。</p>
 *
 * @author bebopze
 * @date 2027-01-02
 */
public final class OptionBtPhaseDirectionContribution {


    private OptionBtPhaseDirectionContribution() {
    }


    public static OptionBsPhaseDirectionContributionDTO calculate(List<ObtTradeDO> trades,
                                                                  LocalDate from,
                                                                  LocalDate to,
                                                                  String currentDirection,
                                                                  Map<String, Double> unrealizedFrom,
                                                                  Map<String, Double> unrealizedTo,
                                                                  Map<String, Double> marketValueFrom,
                                                                  Double phaseStartEquity,
                                                                  Double phaseEndEquity) {

        if (from == null || to == null || to.isBefore(from) || currentDirection == null) {
            return null;
        }


        String current = normalizeDirection(currentDirection);
        if (current == null) return null;
        String carry = "CALL".equals(current) ? "PUT" : "CALL";

        Map<String, Double> realized = new LinkedHashMap<>();
        Map<String, Double> buyFee = new LinkedHashMap<>();
        double currentBuyAmount = 0;
        if (trades != null) {
            for (ObtTradeDO t : trades) {
                if (t == null || t.getTradeDate() == null) continue;
                if (t.getTradeDate().isBefore(from) || t.getTradeDate().isAfter(to)) continue;
                if (t.getTradeType() == null || t.getTradeType() != 1) continue;
                String dir = normalizeDirection(t.getCallPutType());
                if (dir == null) continue;
                if (current.equals(dir) && !"ROLL_BUY".equals(t.getReasonCode()) && t.getAmount() != null) {
                    currentBuyAmount += t.getAmount().doubleValue();
                }
                if (!t.getTradeDate().isAfter(from)) continue;
                double fee = t.getFee() == null ? 0 : t.getFee().doubleValue();
                buyFee.merge(dir, fee, Double::sum);
            }
        }


        for (OptionBtSellReasonPnl.SellPnl sell : OptionBtSellReasonPnl.sellPnls(trades)) {
            if (sell.tradeDate() == null || !sell.tradeDate().isAfter(from) || sell.tradeDate().isAfter(to)) continue;
            String dir = normalizeDirection(sell.callPutType());
            if (dir == null) continue;
            realized.merge(dir, sell.pnl(), Double::sum);
        }


        Map<String, Double> uFrom = normalizeUnrealized(unrealizedFrom);
        Map<String, Double> uTo = normalizeUnrealized(unrealizedTo);
        Map<String, Double> mvFrom = normalizeUnrealized(marketValueFrom);
        DirectionResult cur = result(current, realized, buyFee, uFrom, uTo);
        DirectionResult old = result(carry, realized, buyFee, uFrom, uTo);
        double total = cur.pnl + old.pnl;
        double carryStartMv = mvFrom.getOrDefault(carry, 0.0);


        OptionBsPhaseDirectionContributionDTO dto = new OptionBsPhaseDirectionContributionDTO();
        dto.setCurrentDirection(current);
        dto.setCurrentDirectionLabel(label(current));
        dto.setCurrentDirectionPnl(money(cur.pnl));
        dto.setCurrentDirectionContributionPct(pct(cur.pnl, total));
        dto.setCurrentDirectionBuyAmount(money(currentBuyAmount));
        dto.setCurrentDirectionPnlRatePct(rate(cur.pnl, currentBuyAmount));
        dto.setPhaseStartEquity(phaseStartEquity == null ? null : money(phaseStartEquity));
        dto.setPhaseEndEquity(phaseEndEquity == null ? null : money(phaseEndEquity));
        dto.setCurrentDirectionBuyPositionPct(positionRatio(currentBuyAmount, phaseStartEquity));
        dto.setCurrentDirectionRealizedPnl(money(cur.realized));
        dto.setCurrentDirectionUnrealizedChangePnl(money(cur.unrealizedChange));
        dto.setCurrentDirectionBuyFee(money(cur.buyFee));
        dto.setCarryInDirection(carry);
        dto.setCarryInDirectionLabel(label(carry));
        dto.setCarryInPnl(money(old.pnl));
        dto.setCarryInContributionPct(pct(old.pnl, total));
        dto.setCarryInStartMarketValue(money(carryStartMv));
        dto.setCarryInPnlRatePct(rate(old.pnl, carryStartMv));
        dto.setCarryInPositionPct(positionRatio(carryStartMv, phaseStartEquity));
        dto.setCarryInRealizedPnl(money(old.realized));
        dto.setCarryInUnrealizedChangePnl(money(old.unrealizedChange));
        dto.setCarryInBuyFee(money(old.buyFee));
        dto.setPhaseTotalPnl(money(total));

        return dto;
    }


    private static DirectionResult result(String dir,
                                          Map<String, Double> realized,
                                          Map<String, Double> buyFee,
                                          Map<String, Double> uFrom,
                                          Map<String, Double> uTo) {

        double r = realized.getOrDefault(dir, 0.0);
        double fee = buyFee.getOrDefault(dir, 0.0);
        double uc = uTo.getOrDefault(dir, 0.0) - uFrom.getOrDefault(dir, 0.0);
        return new DirectionResult(r, uc, fee, r + uc - fee);
    }


    private static String normalizeDirection(String direction) {
        if (direction == null) return null;
        String d = direction.trim().toUpperCase();
        if ("C".equals(d) || "CALL".equals(d)) return "CALL";
        if ("P".equals(d) || "PUT".equals(d)) return "PUT";
        return null;
    }

    private static Map<String, Double> normalizeUnrealized(Map<String, Double> source) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (source == null) return out;
        source.forEach((key, value) -> {
            String dir = normalizeDirection(key);
            if (dir != null && value != null) out.merge(dir, value, Double::sum);
        });
        return out;
    }


    private static String label(String direction) {
        return "CALL".equals(direction) ? "认购" : "认沽";
    }


    private static BigDecimal money(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }


    private static BigDecimal pct(double value, double total) {
        return total == 0 ? null : BigDecimal.valueOf(value / total * 100).setScale(4, RoundingMode.HALF_UP);
    }

    private static BigDecimal rate(double pnl, double base) {
        return base == 0 ? null : BigDecimal.valueOf(pnl / base * 100).setScale(4, RoundingMode.HALF_UP);
    }

    /**
     * 仓位占比 = 金额 / 阶段期初总权益 × 100%；期初总权益缺失或为 0 时返回空值。
     */
    private static BigDecimal positionRatio(double amount, Double startEquity) {
        if (startEquity == null || startEquity == 0) return null;
        return BigDecimal.valueOf(amount / startEquity * 100).setScale(4, RoundingMode.HALF_UP);
    }


    private record DirectionResult(double realized, double unrealizedChange, double buyFee, double pnl) {
    }


}