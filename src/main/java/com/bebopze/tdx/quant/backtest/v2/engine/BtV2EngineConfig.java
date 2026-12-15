package com.bebopze.tdx.quant.backtest.v2.engine;


/**
 * v2 引擎配置（全部有默认值，可直接跑）。
 *
 * <p>
 * {@code compat=true} 时与原 v1 的"零成本 + 1 股"口径一致，便于横向对比；
 * {@code compat=false} 时启用佣金/印花税/过户费 + 100 股整手 + 涨跌停不可成交。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public class BtV2EngineConfig {


    /**
     * 初始资金
     */
    public double initialCapital = 100_0000;

    /**
     * 最大持仓只数
     */
    public int maxHoldings = 10;

    /**
     * 单一个股总持仓上限（占账户总资金比例，%）
     */
    public double singleStockMaxPosPct = 5.0;

    /**
     * 涨停不买（v1 的 ztFlag 语义：true=只买涨停；这里简化为 false=买，true=涨停不买）
     */
    public boolean skipLimitUpBuy = true;

    /**
     * 跌停不卖
     */
    public boolean skipLimitDownSell = true;

    /**
     * 卖出条件：收盘价 < MA20（下MA20）
     */
    public boolean sellOnBelowMa20 = true;

    /**
     * 卖出条件：SSF空
     */
    public boolean sellOnSsfBear = true;

    /**
     * 卖出条件：高位爆量上影大阴
     */
    public boolean sellOnHighVolLongUpperBear = true;

    /**
     * 兼容口径：零成本 + 1 股
     */
    public boolean compat = true;

    /**
     * 100 股整手（compat=true 时强制失效）
     */
    public int lotSize = 100;

    public double commissionRate = 0.00025;
    public double minCommission = 5.0;
    public double stampRate = 0.001;
    public double transferRate = 0.00001;

    /**
     * 是否按大盘仓位限制（v1 语义：marketPosLimitFlag）
     */
    public boolean marketPositionLimit = false;

    /**
     * 打板模式（v1 ztFlag：null-不过滤；true-只买涨停；false-只买非涨停）
     */
    public Boolean ztFlag = null;

    /**
     * 候选排序取前 N（v1 ScoreSort 的 N）
     */
    public int scoreSortN = 100;

    /**
     * 单一个股单次买入下限（占账户总资金比例，%，v1 singleStockMinBuyPosPct）
     */
    public double singleStockMinBuyPosPct = 0.0;

    /**
     * 单一个股单次买入上限（占剩余可用资金比例，%，v1 singleStockMaxBuyAvlPct）
     */
    public double singleStockMaxBuyAvlPct = 100.0;

    /**
     * 是否只统计信号（不做交易仿真）
     */
    public boolean signalOnly = false;

    /**
     * failFast：净值不达标 -> 提前淘汰（v1 BacktestStrategy.failFast）
     */
    public boolean failFast = false;

    /**
     * 回测股票类型（1-A股；2-ETF），影响 failFast 的 min_diff
     */
    public int stockType = 1;

    /**
     * failFast 起始自然日（v1 为 A股 70 / ETF 500；长周期建议调大，如 250）
     */
    public int failFastMinDiffAStock = 70;
    public int failFastMinDiffEtf = 500;

    /**
     * 使用 BtV2CondV2（55 个动态 B 条件）求值，而不是 BtV2Evaluator（22 个 v1 条件）
     */
    public boolean useCondV2 = false;

    /**
     * V3 快速候选：按组合条件位图求交，不再用所有组合的交集 poolMask。
     * 必需 useCondV2=true。
     */
    public boolean v3FastCandidates = false;

    /** 偏离率模式：1-绝对值；2-原值 */
    public int pllDeviationMode = 1;

    /** 偏离率阈值 */
    public double pllPct = 3.0;

    /**
     * 熊市/大盘底 是否回落 ETF 策略（纯 B 组合测试时应关闭）
     */
    public boolean etfFallback = true;


    public int lot() {
        return compat ? 1 : Math.max(1, lotSize);
    }

    public double feeBuy(double amount) {
        if (compat) {
            return 0;
        }
        return Math.max(minCommission, amount * commissionRate) + amount * transferRate;
    }

    public double feeSell(double amount) {
        if (compat) {
            return 0;
        }
        return Math.max(minCommission, amount * commissionRate)
                + amount * stampRate
                + amount * transferRate;
    }


}