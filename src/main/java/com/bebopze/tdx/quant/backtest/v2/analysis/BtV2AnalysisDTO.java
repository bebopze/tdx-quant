package com.bebopze.tdx.quant.backtest.v2.analysis;

import com.bebopze.tdx.quant.dal.entity.BtDailyReturnDO;
import com.bebopze.tdx.quant.dal.entity.BtPositionRecordDO;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.dal.entity.BtTradeRecordDO;
import lombok.Data;

import java.util.List;
import java.util.Map;


/**
 * v2 回测分析 - 传输对象（全部新建，不复用 {@code BacktestAnalysisDTO} 的全量聚合结构）。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2AnalysisDTO {


    private BtV2AnalysisDTO() {
    }


    /**
     * 汇总：只含 task 与标量指标，不含任何明细（< 20KB）
     */
    @Data
    public static class Summary {

        private BtTaskDO task;

        /**
         * 派生指标（与 task 字段口径一致，缺失时为空）
         */
        private Map<String, Object> metrics;

        /**
         * 该 task 的日收益条数（用于前端判断是否为空）
         */
        private int dailyReturnCount;

        private String dataRange;
    }


    /**
     * 净值 / 收益率序列：列数组，无对象
     */
    @Data
    public static class Series {

        private String[] tradeDate;

        private double[] nav;
        private double[] marginNav;

        private double[] dailyReturn;
        private double[] marginDailyReturn;

        private double[] profitLossAmount;
        private double[] marginProfitLossAmount;

        private double[] capital;
        private double[] marketValue;
        private double[] avlCapital;
        private double[] buyCapital;
        private double[] sellCapital;

        private double[] marginCapital;
        private double[] marginMarketValue;
        private double[] marginAvlCapital;
        private double[] marginBuyCapital;
        private double[] marginSellCapital;

        private double[] positionPct;
        private double[] positionLimitPct;
        private int[] posCount;

        private String startDate;
        private String endDate;
        private int size;
    }


    /**
     * 单日明细（点击某天时按需拉取，约 100 KB）
     */
    @Data
    public static class DayDetail {

        private String tradeDate;

        private BtDailyReturnDO dailyReturn;

        private List<BtPositionRecordDO> positions;
        private List<BtPositionRecordDO> clearPositions;
        private List<BtTradeRecordDO> trades;
    }


    /**
     * 分页
     */
    @Data
    public static class Page<T> {

        private long total;
        private int page;
        private int size;
        private List<T> list;

        /**
         * 当前筛选区间的汇总（不受分页影响）
         */
        private ListSummary summary;

        public static <T> Page<T> of(long total, int page, int size, List<T> list) {
            Page<T> p = new Page<>();
            p.total = total;
            p.page = page;
            p.size = size;
            p.list = list;
            return p;
        }

        public static <T> Page<T> of(long total, int page, int size, List<T> list, ListSummary summary) {
            Page<T> p = of(total, page, size, list);
            p.summary = summary;
            return p;
        }
    }


    /**
     * 月度收益。
     */
    @Data
    public static class MonthlyReturn {
        private int year;
        private int month;
        private double returnPct;
    }

    /**
     * 卖出原因分布。
     */
    @Data
    public static class SellReason {
        private String reason;
        private long count;
    }

    /**
     * 标的收益贡献。
     */
    @Data
    public static class Contribution {
        private String stockCode;
        private String stockName;
        private double pnl;
        /**
         * 盈利/亏损占比，%
         */
        private double sharePct;
        /**
         * 标的对净值贡献 = pnl / initialCapital
         */
        private double navContribution;
    }

    /**
     * 标的盈利/亏损贡献报表。
     */
    @Data
    public static class ContributionReport {
        private double totalProfit;
        private double totalLoss;
        private List<Contribution> profits = new java.util.ArrayList<>();
        private List<Contribution> losses = new java.util.ArrayList<>();
    }


    /**
     * 列表合计栏。
     */
    @Data
    public static class ListSummary {
        private long count;
        private long quantity;
        private long avlQuantity;
        private double costAmount;
        private double marketValue;
        private double amount;
        private double fee;
        private Double positionPct;
        private double capTotalPnl;
        private double capTotalPnlPct;
        private double capTodayPnl;
        private double capTodayPnlPct;
        private double changePct;
        private double avgHoldingDays;
    }

}