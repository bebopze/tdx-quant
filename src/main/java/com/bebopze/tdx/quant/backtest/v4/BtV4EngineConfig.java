package com.bebopze.tdx.quant.backtest.v4;

import com.bebopze.tdx.quant.backtest.v2.engine.BtV2EngineConfig;

/**
 * v4 动量妖股回测配置。
 *
 * @author: bebopze
 * @date: 2026/12/30
 */
public class BtV4EngineConfig {

    public enum CapitalBaseMode {
        /**
         * 始终使用初始本金
         */
        INITIAL,
        /**
         * 每个交易日收盘后按总权益刷新，用于下一交易日的仓位计算（默认）
         */
        DAILY_CLOSE
    }

    /**
     * 初始本金（同时是净值分母）
     */
    public double initialCapital = 1_000_000;

    /**
     * 本金基准模式
     */
    public CapitalBaseMode capitalBaseMode = CapitalBaseMode.DAILY_CLOSE;

    /**
     * 单只个股买入仓位（占本金基准的百分比）
     */
    public double singleStockBuyPct = 10;

    /**
     * 总仓位上限（占本金基准的百分比）
     */
    public double totalPositionPct = 100;

    /**
     * 费用/整手沿用 v2 默认口径：compat=true，零费用、1 股/手。
     */
    public final BtV2EngineConfig feeModel = new BtV2EngineConfig();

}
