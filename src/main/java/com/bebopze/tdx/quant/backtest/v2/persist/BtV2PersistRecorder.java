package com.bebopze.tdx.quant.backtest.v2.persist;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DaySnapshot;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2Recorder;
import com.bebopze.tdx.quant.dal.entity.BtDailyReturnDO;
import com.bebopze.tdx.quant.dal.entity.BtPositionRecordDO;
import com.bebopze.tdx.quant.dal.entity.BtTradeRecordDO;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;


/**
 * v2 引擎 → bt_* 实体 记录器（单组合落库重放时使用）。
 *
 * <p>
 * 字段填充对齐 v1 的 {@code BtDailyReturnDO / BtTradeRecordDO / BtPositionRecordDO}（含 NOT NULL 列）。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public class BtV2PersistRecorder implements BtV2Recorder {


    private final long taskId;
    private final BtV2Dataset ds;

    public final List<BtDailyReturnDO> dailyReturns = new ArrayList<>();
    public final List<BtTradeRecordDO> trades = new ArrayList<>();
    public final List<BtPositionRecordDO> positions = new ArrayList<>();

    private final double[] prevClose;
    private final double[] yesterdayClose;
    private final double[] maxSinceBuy;
    private final double[] minSinceBuy;

    private double capital = 100_0000;
    private double positionLimitPct = 100;


    public BtV2PersistRecorder(long taskId, BtV2Dataset ds) {
        this.taskId = taskId;
        this.ds = ds;
        int n = ds.stockCount();
        this.prevClose = new double[n];
        this.yesterdayClose = new double[n];
        this.maxSinceBuy = new double[n];
        this.minSinceBuy = new double[n];
        Arrays.fill(prevClose, Double.NaN);
        Arrays.fill(yesterdayClose, Double.NaN);
        Arrays.fill(maxSinceBuy, Double.NaN);
        Arrays.fill(minSinceBuy, Double.NaN);
    }


    @Override
    public void day(int dayIdx,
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
                    double positionLimitPct) {

        this.capital = capital;
        this.positionLimitPct = positionLimitPct;

        // 记录"昨日收盘"，供当日持仓的盈亏计算
        System.arraycopy(prevClose, 0, yesterdayClose, 0, prevClose.length);

        for (int s = 0; s < today.size; s++) {
            double c = today.close[s];
            if (!Double.isNaN(c)) {
                prevClose[s] = c;
            }
        }

        BtDailyReturnDO e = new BtDailyReturnDO();
        e.setTaskId(taskId);
        e.setTradeDate(date(dayIdx));
        e.setDailyReturn(dec(dailyReturn, 4));
        e.setProfitLossAmount(dec(profitLossAmount, 2));
        e.setNav(dec(nav, 4));
        e.setCapital(dec(Math.max(0, capital), 2));
        e.setMarketValue(dec(Math.max(0, marketValue), 2));
        e.setPosCount(posCount);
        e.setPositionPct(dec(clamp(positionPct, 0, 999.99), 2));
        e.setPositionLimitPct(dec(clamp(positionLimitPct, 0, 999.99), 2));
        e.setAvlCapital(dec(Math.max(0, cash), 2));
        e.setBuyCapital(dec(Math.max(0, buyCapital), 2));
        e.setSellCapital(dec(Math.max(0, sellCapital), 2));
        e.setBenchmarkReturn(null);

        dailyReturns.add(e);
    }


    @Override
    public void buy(int dayIdx, int stockOrdinal, BtV2DaySnapshot today, double price, int qty, double amount, double fee) {
        maxSinceBuy[stockOrdinal] = price;
        minSinceBuy[stockOrdinal] = price;

        BtTradeRecordDO e = baseTrade(dayIdx, stockOrdinal, 1, 1, "v2-B");
        e.setPrice(price(price));
        e.setQuantity(qty);
        e.setAmount(dec(amount, 2));
        e.setPositionPct(dec(clamp(capital <= 0 ? 0 : amount / capital * 100, 0, 999.99), 2));
        e.setFee(dec(fee, 2));
        trades.add(e);
    }


    @Override
    public void sell(int dayIdx, int stockOrdinal, BtV2DaySnapshot today, double price, int qty,
                     double amount, double fee, int signalType, String signalDesc,
                     double avgCost, double buyPrice, int buyDay) {
        BtTradeRecordDO e = baseTrade(dayIdx, stockOrdinal, 2, signalType, signalDesc);
        e.setPrice(price(price));
        e.setQuantity(qty);
        e.setAmount(dec(amount, 2));
        e.setPositionPct(dec(clamp(capital <= 0 ? 0 : amount / capital * 100, 0, 999.99), 2));
        e.setFee(dec(fee, 2));
        trades.add(e);

        // 清仓记录（v1 也写 position_type=2；仅整仓卖出时写，减仓 91 不写）
        if (signalType == 2) {
            BtPositionRecordDO c = new BtPositionRecordDO();
            c.setTaskId(taskId);
            c.setTradeDate(date(dayIdx));
            c.setPositionType(2);
            c.setStockId(ds.universe().id(stockOrdinal));
            c.setStockCode(ds.universe().code(stockOrdinal));
            c.setStockName(ds.universe().name(stockOrdinal));
            c.setTopBlockSet("[]");
            c.setAvgCostPrice(price(avgCost));
            c.setClosePrice(price(price));
            c.setChangePct(pct(today.changePct[stockOrdinal]));
            c.setQuantity(qty);
            c.setAvlQuantity(0);
            c.setMarketValue(dec(Math.max(0, price * qty), 2));
            c.setPositionPct(dec(clamp(capital <= 0 ? 0 : price * qty / capital * 100, 0, 9999.99), 2));
            c.setCapTodayPnl(dec(qty * (price - avgCost), 2));
            c.setCapTodayPnlPct(pct(avgCost > 0 ? (price / avgCost - 1) * 100 : 0));
            c.setCapTotalPnl(dec(qty * (price - avgCost), 2));
            c.setCapTotalPnlPct(pct(avgCost > 0 ? (price / avgCost - 1) * 100 : 0));
            c.setPriceTotalReturnPct(pct(buyPrice > 0 ? (price / buyPrice - 1) * 100 : 0));
            c.setPriceMaxReturnPct(pct(buyPrice > 0 ? (maxSinceBuy[stockOrdinal] / buyPrice - 1) * 100 : 0));
            c.setPriceMaxDrawdownPct(pct(buyPrice > 0 ? (minSinceBuy[stockOrdinal] / buyPrice - 1) * 100 : 0));
            c.setBuyDate(date(buyDay));
            c.setBuyPrice(price(buyPrice));
            c.setHoldingDays(Math.max(0, dayIdx - buyDay));
            positions.add(c);
        }
    }


    @Override
    public void position(int dayIdx, int stockOrdinal, BtV2DaySnapshot today, int qty, int avlQty,
                         double avgCost, double buyPrice, int buyDay, int positionType) {

        double close = today.close[stockOrdinal];
        if (Double.isNaN(close)) {
            close = prevClose[stockOrdinal];
        }
        if (Double.isNaN(close)) {
            close = avgCost;
        }
        double prev = yesterdayClose[stockOrdinal];
        if (Double.isNaN(prev) || prev <= 0) {
            prev = close;
        }

        if (Double.isNaN(maxSinceBuy[stockOrdinal]) || close > maxSinceBuy[stockOrdinal]) {
            maxSinceBuy[stockOrdinal] = close;
        }
        if (Double.isNaN(minSinceBuy[stockOrdinal]) || close < minSinceBuy[stockOrdinal]) {
            minSinceBuy[stockOrdinal] = close;
        }

        double mv = qty * close;
        double changePct = today.changePct[stockOrdinal];
        if (Double.isNaN(changePct)) {
            changePct = prev > 0 ? (close / prev - 1) * 100 : 0;
        }

        BtPositionRecordDO e = new BtPositionRecordDO();
        e.setTaskId(taskId);
        e.setTradeDate(date(dayIdx));
        e.setPositionType(positionType);
        e.setStockId(ds.universe().id(stockOrdinal));
        e.setStockCode(ds.universe().code(stockOrdinal));
        e.setStockName(ds.universe().name(stockOrdinal));
        e.setTopBlockSet("[]");
        e.setAvgCostPrice(price(avgCost));
        e.setClosePrice(price(close));
        e.setChangePct(dec(clamp(changePct, -9999.99, 9999.99), 2));
        e.setQuantity(qty);
        e.setAvlQuantity(Math.max(0, avlQty));
        e.setMarketValue(dec(Math.max(0, mv), 2));
        e.setPositionPct(dec(clamp(capital <= 0 ? 0 : mv / capital * 100, 0, 9999.99), 2));
        e.setCapTodayPnl(dec(qty * (close - prev), 2));
        e.setCapTodayPnlPct(pct(prev > 0 ? (close / prev - 1) * 100 : 0));
        e.setCapTotalPnl(dec(qty * (close - avgCost), 2));
        e.setCapTotalPnlPct(pct(avgCost > 0 ? (close / avgCost - 1) * 100 : 0));
        e.setPriceTotalReturnPct(pct(buyPrice > 0 ? (close / buyPrice - 1) * 100 : 0));
        e.setPriceMaxReturnPct(pct(buyPrice > 0 ? (maxSinceBuy[stockOrdinal] / buyPrice - 1) * 100 : 0));
        e.setPriceMaxDrawdownPct(pct(buyPrice > 0 ? (minSinceBuy[stockOrdinal] / buyPrice - 1) * 100 : 0));
        e.setBuyDate(date(buyDay));
        e.setBuyPrice(price(buyPrice));
        e.setHoldingDays(Math.max(0, dayIdx - buyDay));

        positions.add(e);
    }


    private BtTradeRecordDO baseTrade(int dayIdx, int stockOrdinal, int tradeType, int signalType, String signalDesc) {
        BtTradeRecordDO e = new BtTradeRecordDO();
        e.setTaskId(taskId);
        e.setTradeDate(date(dayIdx));
        e.setTradeType(tradeType);
        e.setTradeSignalType(signalType);
        e.setTradeSignalDesc(signalDesc == null ? "" : signalDesc);
        e.setTopBlockSet("[]");
        e.setStockId(ds.universe().id(stockOrdinal));
        e.setStockCode(ds.universe().code(stockOrdinal));
        e.setStockName(ds.universe().name(stockOrdinal));
        return e;
    }


    private LocalDate date(int dayIdx) {
        return ds.calendar().date(dayIdx);
    }

    /**
     * decimal(6,2)：-9999.99 ~ 9999.99
     */
    private static BigDecimal pct(double v) {
        return dec(clamp(v, -9999.99, 9999.99), 2);
    }


    /**
     * decimal(7,3) unsigned：0 ~ 9999.999
     */
    private static BigDecimal price(double v) {
        if (Double.isNaN(v) || v < 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(Math.min(9999.999, v)).setScale(3, java.math.RoundingMode.HALF_UP);
    }


    private static BigDecimal dec(double v, int scale) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(v).setScale(scale, java.math.RoundingMode.HALF_UP);
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

}
