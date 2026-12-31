package com.bebopze.tdx.quant.backtest.v4;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DaySnapshot;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2EngineConfig;
import com.bebopze.tdx.quant.backtest.v2.persist.BtV2PersistRecorder;
import com.bebopze.tdx.quant.dal.entity.BtTradeRecordDO;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.FLAG_LIMIT_DOWN;
import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.FLAG_LIMIT_UP;
import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.FLAG_MA5_BEAR;
import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.FLAG_SSF_BEAR;


/**
 * v4 动量妖股回测引擎。
 *
 * <p>本引擎只实现本轮确认的策略，不引入 v1/v2 的门禁、主线板块、ETF fallback、止盈止损等规则。</p>
 *
 * <p>成交规则：</p>
 * <ul>
 *     <li>正常日：信号日收盘成交</li>
 *     <li>信号日涨停：次日开盘买入（次日仍涨停也以次日开盘价买入）</li>
 *     <li>信号日跌停：次日开盘卖出（次日仍跌停也以次日开盘价卖出）</li>
 *     <li>次日停牌：取消尚未执行的买入；任何持仓遇停牌，复牌首日开盘价全部清仓</li>
 *     <li>T+1：当日买入的股份不能当日卖出</li>
 *     <li>强势卖出：买入后以买入价为基准，每上涨10%一档，按当前持仓卖出20%（动量股）/30%（妖股）</li>
 * </ul>
 *
 * @author: bebopze
 * @date: 2026/12/30
 */
public class BtV4Engine {

    private static final byte TYPE_NONE = 0;
    private static final byte TYPE_MOMENTUM = 1;
    private static final byte TYPE_YAO = 2;

    private static final byte SELL_NONE = 0;
    private static final byte SELL_HALF = 1;
    private static final byte SELL_FULL = 2;

    private static final int SIGNAL_CLEAR = 2;
    private static final int SIGNAL_HALF = 91;
    private static final int SIGNAL_STRONG = 92;

    private static final int STRONG_STEP_PCT = 10;
    private static final int STRONG_MOMENTUM_SELL_PCT = 20;
    private static final int STRONG_YAO_SELL_PCT = 30;


    public static final class Result {
        public int totalDays;
        public int totalTrades;
        public double finalCapital;
        public double finalNav;
        public double totalReturnPct;
        public double annualReturnPct;
        public double maxDrawdownPct;
        public double winPct;
        public double profitFactor;
        public double sharpe;
        public double totalTradeAmount;
        public double profitDaysPct;
        public double drawDaysPct;
        public double lossDaysPct;
        public double holdPosDaysPct;
        public double avgPosWhenHoldPct;
        public double avgPosPct;
    }


    public Result run(BtV2Dataset ds,
                      BtV4SignalStore signals,
                      BtV4EngineConfig cfg,
                      BtV2PersistRecorder recorder) throws IOException {
        return new Book(ds, signals, cfg, recorder).run();
    }


    private static final class Book {

        private final BtV2Dataset ds;
        private final BtV4SignalStore signals;
        private final BtV4EngineConfig cfg;
        private final BtV2EngineConfig feeCfg;
        private final BtV2PersistRecorder recorder;
        private final BtV2DaySnapshot today;
        private final int n;
        private final int dayCount;

        private double cash;
        private double base;
        private double prevCapital;
        private double finalCapital;

        private final double[] lastClose;
        private final int[] qty;
        private final double[] cost;
        private final int[] buyDay;
        private final double[] buyPrice;
        private final byte[] entryType;
        private final boolean[] halfSold;
        private final boolean[] suspended;
        private final double[] realizedPnl;
        private final int[] strongStep;
        private final int[] pendingStrongSteps;

        private final byte[] pendingBuyType;
        private final double[] pendingBuyRps;
        private final byte[] pendingSellKind;
        private final String[] pendingSellDesc;

        private final boolean[] prevM;
        private final boolean[] prevY;
        private final boolean[] hasBar;
        private final boolean[] heldAtStart;
        private final boolean[] mToday;
        private final boolean[] yToday;

        private double dayBuyCapital;
        private double daySellCapital;
        private double totalTradeAmount;

        // 统计
        private int retDays;
        private int closed;
        private int wins;
        private double sumRet;
        private double sumRet2;
        private double sumPosPct;
        private double sumPosPctWhenHold;
        private int posDaysWhenHold;
        private int profitDays;
        private int drawDays;
        private int lossDays;
        private int winDays;
        private int lossDayCount;
        private double sumWinRet;
        private double sumLossRet;
        private double peakNav = 1.0;
        private double maxDrawdown;


        Book(BtV2Dataset ds, BtV4SignalStore signals, BtV4EngineConfig cfg, BtV2PersistRecorder recorder) {
            this.ds = ds;
            this.signals = signals;
            this.cfg = cfg;
            this.feeCfg = cfg.feeModel;
            this.recorder = recorder;
            this.today = ds.newSnapshot();
            this.n = ds.stockCount();
            this.dayCount = ds.dayCount();

            this.cash = cfg.initialCapital;
            this.base = cfg.initialCapital;
            this.prevCapital = cfg.initialCapital;
            this.finalCapital = cfg.initialCapital;

            this.lastClose = new double[n];
            Arrays.fill(lastClose, Double.NaN);
            this.qty = new int[n];
            this.cost = new double[n];
            this.buyDay = new int[n];
            Arrays.fill(buyDay, -1);
            this.buyPrice = new double[n];
            this.entryType = new byte[n];
            this.halfSold = new boolean[n];
            this.suspended = new boolean[n];
            this.realizedPnl = new double[n];
            this.strongStep = new int[n];
            this.pendingStrongSteps = new int[n];

            this.pendingBuyType = new byte[n];
            this.pendingBuyRps = new double[n];
            this.pendingSellKind = new byte[n];
            this.pendingSellDesc = new String[n];

            this.prevM = new boolean[n];
            this.prevY = new boolean[n];
            for (int s = 0; s < n; s++) {
                prevM[s] = signals.initMomentum(s);
                prevY[s] = signals.initYao(s);
            }
            this.hasBar = new boolean[n];
            this.heldAtStart = new boolean[n];
            this.mToday = new boolean[n];
            this.yToday = new boolean[n];
        }


        Result run() throws IOException {
            if (signals.dayCount() != dayCount || signals.stockCount() != n) {
                throw new IllegalArgumentException("v4 信号缓存与数据集维度不一致");
            }

            for (int d = 0; d < dayCount; d++) {
                ds.readDay(d, today);
                dayBuyCapital = 0;
                daySellCapital = 0;

                for (int s = 0; s < n; s++) {
                    hasBar[s] = hasBar(today, s);
                    heldAtStart[s] = qty[s] > 0;
                    mToday[s] = false;
                    yToday[s] = false;
                }

                openSells(d);
                openBuys(d);
                closeSignals(d);
                closeSells(d);
                closeBuys(d);

                // 信号状态推进：只有当日有 K 线才推进；停牌日保持上次状态
                for (int s = 0; s < n; s++) {
                    if (hasBar[s]) {
                        prevM[s] = mToday[s];
                        prevY[s] = yToday[s];
                        lastClose[s] = today.close[s];
                    }
                }

                endOfDay(d);
            }

            return result();
        }


        // ---------------------------------------------------------------- 开盘：卖出（复牌清仓 / 前一交易日跌停待卖）

        private void openSells(int d) {
            for (int s = 0; s < n; s++) {
                if (qty[s] <= 0) {
                    pendingSellKind[s] = 0;
                    pendingSellDesc[s] = null;
                    pendingStrongSteps[s] = 0;
                    continue;
                }

                if (!hasBar[s]) {
                    // 停牌：不能卖；复牌首日开盘统一清仓
                    suspended[s] = true;
                    pendingSellKind[s] = 0;
                    pendingSellDesc[s] = null;
                    pendingStrongSteps[s] = 0;
                    continue;
                }

                if (suspended[s]) {
                    // 复牌首日 -> 开盘全部清仓
                    sell(s, qty[s], today.open[s], d, "停牌复牌清仓", 2);
                    suspended[s] = false;
                    pendingSellKind[s] = 0;
                    pendingSellDesc[s] = null;
                    pendingStrongSteps[s] = 0;
                    continue;
                }

                // 前一日跌停的强势卖出，优先于普通待卖单在次日开盘执行
                int pendingStrong = pendingStrongSteps[s];
                if (pendingStrong > 0) {
                    pendingStrongSteps[s] = 0;
                    executeStrongSells(s, d, today.open[s], pendingStrong, true);
                }

                byte kind = pendingSellKind[s];
                if (kind != SELL_NONE) {
                    String desc = pendingSellDesc[s];
                    pendingSellKind[s] = 0;
                    pendingSellDesc[s] = null;

                    int sellQty = kind == SELL_HALF ? qty[s] / 2 : qty[s];
                    if (sellQty > 0) {
                        sell(s, sellQty, today.open[s], d, desc,
                             kind == SELL_FULL ? SIGNAL_CLEAR : SIGNAL_HALF);
                    }
                }
            }
        }


        // ---------------------------------------------------------------- 开盘：待买入队列（信号日 RPS五线和排序）

        private void openBuys(int d) {
            List<Integer> pending = new ArrayList<>();
            for (int s = 0; s < n; s++) {
                if (pendingBuyType[s] != TYPE_NONE) {
                    pending.add(s);
                }
            }
            pending.sort((a, b) -> compareRps(pendingBuyRps[a], pendingBuyRps[b], a, b));

            double marketValue = marketValue(true);
            for (int s : pending) {
                byte type = pendingBuyType[s];
                pendingBuyType[s] = TYPE_NONE;

                // 次日停牌 -> 取消买入
                if (!hasBar[s]) {
                    continue;
                }
                if (qty[s] > 0) {
                    continue;
                }
                double px = today.open[s];
                if (Double.isNaN(px) || px <= 0) {
                    continue;
                }

                double target = base * cfg.singleStockBuyPct / 100.0;
                double capRemaining = base * cfg.totalPositionPct / 100.0 - marketValue;
                double budget = Math.min(target, Math.min(cash, capRemaining));
                int buyQty = calcBuyQty(budget, px);
                if (buyQty <= 0) {
                    continue;
                }

                marketValue += buy(s, buyQty, px, d, type, descBuy(type, true));
            }
        }


        // ---------------------------------------------------------------- 收盘：信号与类型升级

        private void closeSignals(int d) {
            for (int s = 0; s < n; s++) {
                if (hasBar[s]) {
                    mToday[s] = signals.momentum(d, s);
                    yToday[s] = signals.yao(d, s);
                }
            }
        }


        // ---------------------------------------------------------------- 收盘：卖出

        private void closeSells(int d) {
            for (int s = 0; s < n; s++) {
                if (qty[s] <= 0 || !hasBar[s]) {
                    continue;
                }

                // 动量股持仓后续转妖股：升级为妖股卖出规则；妖股不降级
                if (entryType[s] == TYPE_MOMENTUM && yToday[s]) {
                    entryType[s] = TYPE_YAO;
                }

                // T+1
                if (buyDay[s] >= d) {
                    continue;
                }

                double close = today.close[s];
                boolean limitDown = today.hasFlag(s, FLAG_LIMIT_DOWN);

                // 强势卖出：以买入价为基准，每上涨10%一档，卖出当时持仓的20%/30%
                int strongTarget = strongSellStep(close, buyPrice[s]);
                if (strongTarget > strongStep[s]) {
                    int newSteps = strongTarget - strongStep[s];
                    strongStep[s] = strongTarget;
                    if (limitDown) {
                        pendingStrongSteps[s] = newSteps;
                    } else {
                        executeStrongSells(s, d, close, newSteps, false);
                    }
                }

                boolean ma5Bear = today.hasFlag(s, FLAG_MA5_BEAR);
                boolean ssfBear = today.hasFlag(s, FLAG_SSF_BEAR);
                boolean downMA5 = close < today.ma5[s];
                boolean downMA10 = close < today.ma10[s];
                boolean downSSF = close < today.ssf[s];

                byte sellKind = SELL_NONE;
                String reason = null;

                if (entryType[s] == TYPE_YAO) {
                    if (downMA5) {
                        sellKind = SELL_FULL;
                        reason = "妖股-下MA5清仓";
                    } else if (downSSF) {
                        sellKind = SELL_FULL;
                        reason = "妖股-下SSF清仓";
                    }
                } else {
                    if (ma5Bear) {
                        sellKind = SELL_FULL;
                        reason = "动量股-MA5空清仓";
                    } else if (downMA10) {
                        sellKind = SELL_FULL;
                        reason = "动量股-下MA10清仓";
                    } else if (ssfBear) {
                        sellKind = SELL_FULL;
                        reason = "动量股-SSF空清仓";
                    } else if (!halfSold[s] && downMA5) {
                        sellKind = SELL_HALF;
                        reason = "动量股-下MA5减半";
                    } else if (!halfSold[s] && downSSF) {
                        sellKind = SELL_HALF;
                        reason = "动量股-下SSF减半";
                    }
                }

                if (sellKind == SELL_NONE) {
                    continue;
                }

                if (limitDown) {
                    // 跌停当天不能卖 -> 次日开盘执行；次日再跌停也按开盘价执行
                    pendingSellKind[s] = sellKind;
                    pendingSellDesc[s] = reason + "（跌停次日开盘）";
                    continue;
                }

                int sellQty = sellKind == SELL_HALF ? qty[s] / 2 : qty[s];
                if (sellQty > 0) {
                    sell(s, sellQty, close, d, reason, sellKind == SELL_FULL ? SIGNAL_CLEAR : SIGNAL_HALF);
                }
            }
        }


        // ---------------------------------------------------------------- 收盘：买入

        private void closeBuys(int d) {
            List<Integer> candidates = new ArrayList<>();
            for (int s = 0; s < n; s++) {
                if (!hasBar[s]) {
                    continue;
                }
                boolean m = mToday[s];
                boolean y = yToday[s];
                boolean mEvent = m && !prevM[s];
                boolean yEvent = y && !prevY[s];

                // 仅空仓可买；不在持仓期间追加；卖出当天（heldAtStart）不买回
                if (!heldAtStart[s] && qty[s] == 0 && (mEvent || yEvent)) {
                    candidates.add(s);
                }
            }
            candidates.sort((a, b) -> compareRps(today.rpsSum5[a], today.rpsSum5[b], a, b));

            double marketValue = marketValue(false);
            for (int s : candidates) {
                byte type = yToday[s] ? TYPE_YAO : TYPE_MOMENTUM;

                if (today.hasFlag(s, FLAG_LIMIT_UP)) {
                    pendingBuyType[s] = type;
                    pendingBuyRps[s] = today.rpsSum5[s];
                    continue;
                }

                double px = today.close[s];
                if (Double.isNaN(px) || px <= 0) {
                    continue;
                }

                double target = base * cfg.singleStockBuyPct / 100.0;
                double capRemaining = base * cfg.totalPositionPct / 100.0 - marketValue;
                double budget = Math.min(target, Math.min(cash, capRemaining));
                int buyQty = calcBuyQty(budget, px);
                if (buyQty <= 0) {
                    continue;
                }

                marketValue += buy(s, buyQty, px, d, type, descBuy(type, false));
            }
        }


        // ---------------------------------------------------------------- 日终

        private void endOfDay(int d) {
            double mkt = marketValue(false);
            double capital = cash + mkt;
            double dr = prevCapital <= 0 ? 0 : capital / prevCapital - 1;
            double pnl = capital - prevCapital;
            prevCapital = capital;
            finalCapital = capital;

            double nav = capital / cfg.initialCapital;
            if (nav > peakNav) {
                peakNav = nav;
            }
            double dd = 1 - nav / peakNav;
            if (dd > maxDrawdown) {
                maxDrawdown = dd;
            }

            retDays++;
            sumRet += dr;
            sumRet2 += dr * dr;

            int posCount = 0;
            for (int s = 0; s < n; s++) {
                if (qty[s] > 0) {
                    posCount++;
                }
            }

            if (dr > 0) {
                profitDays++;
                sumWinRet += dr;
                winDays++;
            } else if (dr < 0) {
                lossDays++;
                sumLossRet += Math.abs(dr);
                lossDayCount++;
            } else {
                drawDays++;
            }

            double posPct = capital <= 0 ? 0 : mkt / capital * 100;
            sumPosPct += posPct;
            if (posCount > 0) {
                posDaysWhenHold++;
                sumPosPctWhenHold += posPct;
            }

            recorder.day(d, today, nav, capital, mkt, cash, dayBuyCapital, daySellCapital,
                         dr, pnl, posCount, posPct, cfg.totalPositionPct);

            for (int s = 0; s < n; s++) {
                if (qty[s] > 0) {
                    double avgCost = cost[s] / qty[s];
                    int avlQty = buyDay[s] < d ? qty[s] : 0;
                    recorder.position(d, s, today, qty[s], avlQty, avgCost, buyPrice[s], buyDay[s], 1);
                }
            }

            // 本金基准：每日收盘刷新（供下一交易日仓位计算）
            if (cfg.capitalBaseMode == BtV4EngineConfig.CapitalBaseMode.DAILY_CLOSE) {
                base = capital;
            }
        }


        // ---------------------------------------------------------------- 交易

        private double buy(int s, int buyQty, double price, int d, byte type, String desc) {
            double amount = price * buyQty;
            double fee = feeCfg.feeBuy(amount);
            cash -= amount + fee;
            dayBuyCapital += amount;
            totalTradeAmount += amount;

            recorder.buy(d, s, today, price, buyQty, amount, fee);
            BtTradeRecordDO trade = recorder.trades.get(recorder.trades.size() - 1);
            trade.setTradeSignalDesc(desc);

            qty[s] = buyQty;
            cost[s] = amount + fee;
            buyDay[s] = d;
            buyPrice[s] = price;
            entryType[s] = type;
            halfSold[s] = false;
            strongStep[s] = 0;
            pendingStrongSteps[s] = 0;
            suspended[s] = false;
            realizedPnl[s] = 0;
            return amount;
        }


        /**
         * @param signalType 2-清仓（v2 约定，写入清仓记录）；91-减半；92-强势卖出
         */
        private void sell(int s, int sellQty, double price, int d, String desc, int signalType) {
            double amount = price * sellQty;
            double fee = feeCfg.feeSell(amount);
            double proceeds = amount - fee;
            double avgCost = qty[s] <= 0 ? 0 : cost[s] / qty[s];
            double costPart = avgCost * sellQty;

            recorder.sell(d, s, today, price, sellQty, amount, fee, signalType, desc,
                          avgCost, buyPrice[s], buyDay[s]);

            cash += proceeds;
            daySellCapital += amount;
            totalTradeAmount += amount;
            realizedPnl[s] += proceeds - costPart;

            qty[s] -= sellQty;
            cost[s] -= costPart;

            if (signalType == 2) {
                closed++;
                if (realizedPnl[s] > 0) {
                    wins++;
                }
            } else if (signalType == SIGNAL_HALF) {
                halfSold[s] = true;
            }

            if (qty[s] <= 0) {
                qty[s] = 0;
                cost[s] = 0;
                halfSold[s] = false;
                suspended[s] = false;
                entryType[s] = TYPE_NONE;
                buyDay[s] = -1;
                realizedPnl[s] = 0;
                strongStep[s] = 0;
                pendingStrongSteps[s] = 0;
            }
        }


        /**
         * 按 10% 档位卖出当前持仓；每档卖出比例按当时的动量/妖股类型确定。
         * level 越大，表示累计上涨档位越高；同一天跨多档时逐档按剩余持仓计算。
         */
        private void executeStrongSells(int s, int d, double price, int steps, boolean openExec) {
            for (int k = 0; k < steps; k++) {
                int ratePct = entryType[s] == TYPE_YAO ? STRONG_YAO_SELL_PCT : STRONG_MOMENTUM_SELL_PCT;
                int sellQty = (int) ((long) qty[s] * ratePct / 100L);
                if (sellQty <= 0) {
                    break;
                }
                int level = strongStep[s] - steps + k + 1;
                sell(s, sellQty, price, d, descStrong(entryType[s], level, ratePct, openExec), SIGNAL_STRONG);
            }
        }


        private static int strongSellStep(double price, double buyPrice) {
            if (buyPrice <= 0 || !Double.isFinite(price) || !Double.isFinite(buyPrice)) {
                return 0;
            }
            double steps = (price / buyPrice - 1.0) * (100.0 / STRONG_STEP_PCT);
            // 12/10 - 1 这类二进制浮点误差会导致 floor 少算一档，加极小容差
            return Math.max(0, (int) Math.floor(steps + 1e-9));
        }


        private static String descStrong(byte type, int level, int ratePct, boolean openExec) {
            String s = (type == TYPE_YAO ? "妖股" : "动量股")
                    + "-强势卖出+" + (level * STRONG_STEP_PCT) + "%"
                    + "（减仓" + ratePct + "%）";
            return openExec ? s + "（跌停次日开盘）" : s;
        }


        private double marketValue(boolean useOpen) {
            double mv = 0;
            for (int s = 0; s < n; s++) {
                if (qty[s] <= 0) {
                    continue;
                }
                double px;
                if (hasBar[s]) {
                    px = useOpen ? today.open[s] : today.close[s];
                } else {
                    px = lastClose[s];
                }
                if (!Double.isNaN(px) && px > 0) {
                    mv += qty[s] * px;
                }
            }
            return mv;
        }


        private int calcBuyQty(double budget, double price) {
            if (budget <= 0 || price <= 0 || cash <= 0) {
                return 0;
            }
            int lot = feeCfg.lot();
            int q = (int) (budget / price / lot) * lot;
            while (q > 0 && q * price + feeCfg.feeBuy(q * price) > cash) {
                q -= lot;
            }
            return q;
        }


        private Result result() {
            Result r = new Result();
            r.totalDays = Math.max(1, retDays);
            r.totalTrades = recorder.trades.size();
            r.finalCapital = finalCapital;
            r.finalNav = finalCapital / cfg.initialCapital;
            r.totalReturnPct = (r.finalNav - 1) * 100;
            r.annualReturnPct = (Math.pow(Math.max(1e-9, r.finalNav), 252.0 / r.totalDays) - 1) * 100;
            r.maxDrawdownPct = maxDrawdown * 100;
            r.winPct = closed == 0 ? 0 : wins * 100.0 / closed;
            r.profitFactor = winDays == 0 || lossDayCount == 0 ? 0
                    : (sumWinRet / winDays) / (sumLossRet / lossDayCount);
            r.sharpe = sharpe(sumRet, sumRet2, retDays);
            r.totalTradeAmount = totalTradeAmount;
            r.profitDaysPct = retDays == 0 ? 0 : profitDays * 100.0 / retDays;
            r.drawDaysPct = retDays == 0 ? 0 : drawDays * 100.0 / retDays;
            r.lossDaysPct = retDays == 0 ? 0 : lossDays * 100.0 / retDays;
            r.holdPosDaysPct = retDays == 0 ? 0 : posDaysWhenHold * 100.0 / retDays;
            r.avgPosWhenHoldPct = posDaysWhenHold == 0 ? 0 : sumPosPctWhenHold / posDaysWhenHold;
            r.avgPosPct = retDays == 0 ? 0 : sumPosPct / retDays;
            return r;
        }


        private static double sharpe(double sumRet, double sumRet2, int days) {
            if (days == 0) {
                return 0;
            }
            double mean = sumRet / days;
            double var = Math.max(0, sumRet2 / days - mean * mean);
            double sd = Math.sqrt(var);
            return sd == 0 ? 0 : mean / sd * Math.sqrt(252);
        }


        private static boolean hasBar(BtV2DaySnapshot t, int s) {
            return !Double.isNaN(t.open[s]) && t.open[s] > 0
                    && !Double.isNaN(t.close[s]) && t.close[s] > 0;
        }


        private static int compareRps(double a, double b, int sa, int sb) {
            boolean na = Double.isNaN(a);
            boolean nb = Double.isNaN(b);
            if (na && nb) return Integer.compare(sa, sb);
            if (na) return 1;
            if (nb) return -1;
            int c = Double.compare(b, a);
            return c != 0 ? c : Integer.compare(sa, sb);
        }


        private static String descBuy(byte type, boolean openExec) {
            String s = type == TYPE_YAO ? "妖股买入" : "动量股买入";
            return openExec ? s + "（涨停次日开盘）" : s;
        }
    }

}
