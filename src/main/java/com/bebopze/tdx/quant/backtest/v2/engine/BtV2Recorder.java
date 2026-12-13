package com.bebopze.tdx.quant.backtest.v2.engine;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DaySnapshot;


/**
 * v2 引擎 - 结果记录回调（用于落库 / 导出；不记录时传 null）。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public interface BtV2Recorder {


    /**
     * 日终
     */
    void day(int dayIdx,
             BtV2DaySnapshot today,
             double nav,
             double capital,
             double marketValue,
             double cash,
             double buyCapital,
             double sellCapital,
             double dailyReturn,
             double profitLossAmount,
             int posCount,
             double positionPct,
             double positionLimitPct);


    /**
     * 买入成交
     */
    void buy(int dayIdx, int stockOrdinal, BtV2DaySnapshot today, double price, int qty, double amount, double fee);


    /**
     * 卖出成交（signalType：2-卖出；91-等比减仓）
     */
    void sell(int dayIdx, int stockOrdinal, BtV2DaySnapshot today, double price, int qty, double amount,
              double fee, int signalType, String signalDesc,
              double avgCost, double buyPrice, int buyDay);


    /**
     * 每日持仓快照
     */
    void position(int dayIdx, int stockOrdinal, BtV2DaySnapshot today, int qty, int avlQty,
                  double avgCost, double buyPrice, int buyDay, int positionType);

}
