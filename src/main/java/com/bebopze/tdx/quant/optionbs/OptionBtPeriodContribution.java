package com.bebopze.tdx.quant.optionbs;

import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPeriodContributionDTO;
import com.bebopze.tdx.quant.dal.entity.ObtTradeDO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;


/**
 * 期权 BS 回测 - 阶段区间标的盈亏贡献。
 *
 * <p>阶段视图的收益率是“阶段首个净值日收盘 → 阶段最后净值日收盘”的权益变化，
 * 因此贡献也必须包含期初已有持仓在本阶段的市值变动、期末未实现盈亏和区间买入费用，
 * 不能只按清仓日汇总完整持仓周期盈亏。</p>
 *
 * <p>边界：区间起始日当天已经反映在阶段期初权益中，故已实现盈亏、买入费用均取
 * {@code > from && <= to}；未实现盈亏取 {@code to 日快照 - from 日快照}。</p>
 *
 * @author bebopze
 * @date 2027-01-02
 */
public final class OptionBtPeriodContribution {


    private OptionBtPeriodContribution() {
    }


    public static List<OptionBsPeriodContributionDTO> calculate(List<ObtTradeDO> trades,
                                                                LocalDate from,
                                                                LocalDate to,
                                                                Map<String, Double> unrealizedFrom,
                                                                Map<String, Double> unrealizedTo) {
        if (to == null || (from != null && to.isBefore(from))) return new ArrayList<>();
        boolean hasFrom = from != null;

        Map<String, Double> realized = new LinkedHashMap<>();
        Map<String, Double> buyFee = new LinkedHashMap<>();
        if (trades != null) {
            for (ObtTradeDO t : trades) {
                if (t == null || t.getTradeDate() == null) continue;
                if ((hasFrom && !t.getTradeDate().isAfter(from)) || t.getTradeDate().isAfter(to)) continue;
                if (t.getTradeType() == null || t.getTradeType() != 1) continue;
                String code = t.getUnderlyingCode();
                if (code == null) continue;
                double fee = t.getFee() == null ? 0 : t.getFee().doubleValue();
                buyFee.merge(code, fee, Double::sum);
            }
        }

        for (OptionBtSellReasonPnl.SellPnl sell : OptionBtSellReasonPnl.sellPnls(trades)) {
            if (sell.tradeDate() == null) continue;
            if ((hasFrom && !sell.tradeDate().isAfter(from)) || sell.tradeDate().isAfter(to)) continue;
            if (sell.underlyingCode() == null) continue;
            realized.merge(sell.underlyingCode(), sell.pnl(), Double::sum);
        }

        Map<String, Double> uFrom = !hasFrom || unrealizedFrom == null ? new LinkedHashMap<>() : unrealizedFrom;
        Map<String, Double> uTo = unrealizedTo == null ? new LinkedHashMap<>() : unrealizedTo;
        Set<String> codes = new LinkedHashSet<>();
        codes.addAll(realized.keySet());
        codes.addAll(buyFee.keySet());
        codes.addAll(uFrom.keySet());
        codes.addAll(uTo.keySet());

        List<Row> rows = new ArrayList<>();
        double total = 0;
        for (String code : codes) {
            double r = realized.getOrDefault(code, 0.0);
            double uc = uTo.getOrDefault(code, 0.0) - uFrom.getOrDefault(code, 0.0);
            double fee = buyFee.getOrDefault(code, 0.0);
            double pnl = r + uc - fee;
            total += pnl;
            rows.add(new Row(code, pnl, r, uc, fee));
        }
        rows.sort(Comparator.comparingDouble(Row::pnl).reversed()
                            .thenComparing(Row::code, Comparator.nullsLast(Comparator.naturalOrder())));

        double finalTotal = total;
        List<OptionBsPeriodContributionDTO> out = new ArrayList<>(rows.size());
        for (Row row : rows) {
            OptionBsPeriodContributionDTO dto = new OptionBsPeriodContributionDTO();
            dto.setUnderlyingCode(row.code);
            dto.setPnl(money(row.pnl));
            dto.setRealizedPnl(money(row.realizedPnl));
            dto.setUnrealizedChangePnl(money(row.unrealizedChangePnl));
            dto.setBuyFee(money(row.buyFee));
            dto.setContributionPct(finalTotal == 0 ? null
                                           : BigDecimal.valueOf(row.pnl / finalTotal * 100)
                                                       .setScale(4, RoundingMode.HALF_UP));
            out.add(dto);
        }
        return out;
    }


    private static BigDecimal money(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }


    private record Row(String code, double pnl, double realizedPnl, double unrealizedChangePnl, double buyFee) {
    }


}