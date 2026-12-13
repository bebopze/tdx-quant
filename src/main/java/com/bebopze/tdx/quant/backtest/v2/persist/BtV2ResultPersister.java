package com.bebopze.tdx.quant.backtest.v2.persist;

import com.bebopze.tdx.quant.dal.entity.BtDailyReturnDO;
import com.bebopze.tdx.quant.dal.entity.BtPositionRecordDO;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.dal.entity.BtTradeRecordDO;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;


/**
 * v2 结果落库（纯 JDBC；Spring 与 CLI 共用）。
 *
 * <p>
 * 表结构完全复用现有 {@code bt_task / bt_daily_return / bt_trade_record_* / bt_position_record_*}，
 * 写出的数据可直接被现有 {@code /api/backtest/analysis}、`/task/list` 读取。
 *
 * <p>
 * 分片与 v1 一致：db = {@code task_id % 2}，table = {@code (task_id/2) % 100}。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2ResultPersister {


    private static final int BATCH = 1000;

    /**
     * 分片表 id 无 AUTO_INCREMENT，需自行生成（时间戳高位 + 自增，避免与 v1 snowflake 冲突）
     */
    private static final AtomicLong ID_SEQ = new AtomicLong(System.currentTimeMillis() << 20);


    private BtV2ResultPersister() {
    }


    public static long nextId() {
        return ID_SEQ.incrementAndGet();
    }


    // =================================================================================================================
    // bt_task

    public static long insertTask(Connection cn, BtTaskDO t) throws SQLException {
        String sql = "INSERT INTO bt_task"
                + " (batch_no, stock_type, status, favorite_flag, fail_fast_flag,"
                + "  buy_strategy, sell_strategy, top_block_strategy,"
                + "  start_date, end_date, initial_capital, final_capital,"
                + "  total_trades, total_trade_amount, initial_nav, final_nav, total_days,"
                + "  total_return_pct, annual_return_pct, win_pct, profit_factor, max_drawdown_pct,"
                + "  profit_days_pct, draw_days_pct, loss_days_pct, hold_pos_days_pct, clear_pos_days_pct,"
                + "  avg_pos_when_hold_pct, avg_pos_pct, avg_pos_when_hold_count, avg_pos_count, sharpe_ratio,"
                + "  trade_stat_result, drawdown_result, ext_data)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";

        try (PreparedStatement ps = cn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            int i = 1;
            ps.setObject(i++, t.getBatchNo());
            ps.setObject(i++, t.getStockType());
            ps.setObject(i++, t.getStatus());
            ps.setObject(i++, t.getFavoriteFlag());
            ps.setObject(i++, t.getFailFastFlag());
            ps.setString(i++, t.getBuyStrategy());
            ps.setString(i++, t.getSellStrategy());
            ps.setString(i++, t.getTopBlockStrategy());
            ps.setObject(i++, t.getStartDate());
            ps.setObject(i++, t.getEndDate());
            ps.setBigDecimal(i++, t.getInitialCapital());
            ps.setBigDecimal(i++, t.getFinalCapital());
            ps.setObject(i++, t.getTotalTrades());
            ps.setBigDecimal(i++, t.getTotalTradeAmount());
            ps.setBigDecimal(i++, t.getInitialNav());
            ps.setBigDecimal(i++, t.getFinalNav());
            ps.setObject(i++, t.getTotalDays());
            ps.setBigDecimal(i++, t.getTotalReturnPct());
            ps.setBigDecimal(i++, t.getAnnualReturnPct());
            ps.setBigDecimal(i++, t.getWinPct());
            ps.setBigDecimal(i++, t.getProfitFactor());
            ps.setBigDecimal(i++, t.getMaxDrawdownPct());
            ps.setBigDecimal(i++, t.getProfitDaysPct());
            ps.setBigDecimal(i++, t.getDrawDaysPct());
            ps.setBigDecimal(i++, t.getLossDaysPct());
            ps.setBigDecimal(i++, t.getHoldPosDaysPct());
            ps.setBigDecimal(i++, t.getClearPosDaysPct());
            ps.setBigDecimal(i++, t.getAvgPosWhenHoldPct());
            ps.setBigDecimal(i++, t.getAvgPosPct());
            ps.setBigDecimal(i++, t.getAvgPosWhenHoldCount());
            ps.setBigDecimal(i++, t.getAvgPosCount());
            ps.setBigDecimal(i++, t.getSharpeRatio());
            ps.setString(i++, t.getTradeStatResult());
            ps.setString(i++, t.getDrawdownResult());
            ps.setString(i, t.getExtData());

            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
            }
        }
        throw new SQLException("bt_task 插入失败（未返回主键）");
    }


    // =================================================================================================================
    // bt_daily_return

    public static int insertDailyReturns(Connection cn, List<BtDailyReturnDO> list) throws SQLException {
        if (list == null || list.isEmpty()) {
            return 0;
        }
        String sql = "INSERT INTO bt_daily_return"
                + " (task_id, trade_date, profit_loss_amount, daily_return, nav, capital, market_value,"
                + "  pos_count, position_pct, position_limit_pct, avl_capital, buy_capital, sell_capital, benchmark_return)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)";

        int n = 0;
        try (PreparedStatement ps = cn.prepareStatement(sql)) {
            int k = 0;
            for (BtDailyReturnDO e : list) {
                int i = 1;
                ps.setLong(i++, e.getTaskId());
                ps.setObject(i++, e.getTradeDate());
                ps.setBigDecimal(i++, e.getProfitLossAmount());
                ps.setBigDecimal(i++, e.getDailyReturn());
                ps.setBigDecimal(i++, e.getNav());
                ps.setBigDecimal(i++, e.getCapital());
                ps.setBigDecimal(i++, e.getMarketValue());
                ps.setInt(i++, e.getPosCount());
                ps.setBigDecimal(i++, e.getPositionPct());
                ps.setBigDecimal(i++, e.getPositionLimitPct());
                ps.setBigDecimal(i++, e.getAvlCapital());
                ps.setBigDecimal(i++, e.getBuyCapital());
                ps.setBigDecimal(i++, e.getSellCapital());
                ps.setObject(i, e.getBenchmarkReturn());
                ps.addBatch();
                if (++k % BATCH == 0) {
                    ps.executeBatch();
                    n += k;
                    k = 0;
                }
            }
            if (k > 0) {
                ps.executeBatch();
                n += k;
            }
        }
        return n;
    }


    // =================================================================================================================
    // bt_trade_record_*

    public static int insertTrades(Connection cn, long taskId, List<BtTradeRecordDO> list) throws SQLException {
        if (list == null || list.isEmpty()) {
            return 0;
        }
        String table = shardTable(cn, "bt_trade_record", taskId);
        String sql = "INSERT INTO " + table
                + " (id, task_id, trade_date, trade_type, trade_signal_type, trade_signal_desc, top_block_set,"
                + "  stock_id, stock_code, stock_name, price, quantity, amount, position_pct, fee)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";

        int n = 0;
        try (PreparedStatement ps = cn.prepareStatement(sql)) {
            int k = 0;
            for (BtTradeRecordDO e : list) {
                int i = 1;
                ps.setLong(i++, nextId());
                ps.setLong(i++, taskId);
                ps.setObject(i++, e.getTradeDate());
                ps.setInt(i++, e.getTradeType());
                ps.setInt(i++, e.getTradeSignalType());
                ps.setString(i++, e.getTradeSignalDesc());
                ps.setString(i++, e.getTopBlockSet());
                ps.setLong(i++, e.getStockId());
                ps.setString(i++, e.getStockCode());
                ps.setString(i++, e.getStockName());
                ps.setBigDecimal(i++, e.getPrice());
                ps.setInt(i++, e.getQuantity());
                ps.setBigDecimal(i++, e.getAmount());
                ps.setBigDecimal(i++, e.getPositionPct());
                ps.setBigDecimal(i, e.getFee());
                ps.addBatch();
                if (++k % BATCH == 0) {
                    ps.executeBatch();
                    n += k;
                    k = 0;
                }
            }
            if (k > 0) {
                ps.executeBatch();
                n += k;
            }
        }
        return n;
    }


    // =================================================================================================================
    // bt_position_record_*

    public static int insertPositions(Connection cn, long taskId, List<BtPositionRecordDO> list) throws SQLException {
        if (list == null || list.isEmpty()) {
            return 0;
        }
        String table = shardTable(cn, "bt_position_record", taskId);
        String sql = "INSERT INTO " + table
                + " (id, task_id, trade_date, position_type, stock_id, stock_code, stock_name, top_block_set,"
                + "  avg_cost_price, close_price, change_pct, quantity, avl_quantity, market_value, position_pct,"
                + "  cap_today_pnl, cap_today_pnl_pct, cap_total_pnl, cap_total_pnl_pct,"
                + "  price_total_return_pct, price_max_return_pct, price_max_drawdown_pct,"
                + "  buy_date, buy_price, holding_days)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";

        int n = 0;
        try (PreparedStatement ps = cn.prepareStatement(sql)) {
            int k = 0;
            for (BtPositionRecordDO e : list) {
                int i = 1;
                ps.setLong(i++, nextId());
                ps.setLong(i++, taskId);
                ps.setObject(i++, e.getTradeDate());
                ps.setInt(i++, e.getPositionType());
                ps.setLong(i++, e.getStockId());
                ps.setString(i++, e.getStockCode());
                ps.setString(i++, e.getStockName());
                ps.setString(i++, e.getTopBlockSet());
                ps.setBigDecimal(i++, e.getAvgCostPrice());
                ps.setBigDecimal(i++, e.getClosePrice());
                ps.setBigDecimal(i++, e.getChangePct());
                ps.setInt(i++, e.getQuantity());
                ps.setInt(i++, e.getAvlQuantity());
                ps.setBigDecimal(i++, e.getMarketValue());
                ps.setBigDecimal(i++, e.getPositionPct());
                ps.setBigDecimal(i++, e.getCapTodayPnl());
                ps.setBigDecimal(i++, e.getCapTodayPnlPct());
                ps.setBigDecimal(i++, e.getCapTotalPnl());
                ps.setBigDecimal(i++, e.getCapTotalPnlPct());
                ps.setBigDecimal(i++, e.getPriceTotalReturnPct());
                ps.setBigDecimal(i++, e.getPriceMaxReturnPct());
                ps.setBigDecimal(i++, e.getPriceMaxDrawdownPct());
                ps.setObject(i++, e.getBuyDate());
                ps.setBigDecimal(i++, e.getBuyPrice());
                ps.setInt(i, e.getHoldingDays());
                ps.addBatch();
                if (++k % BATCH == 0) {
                    ps.executeBatch();
                    n += k;
                    k = 0;
                }
            }
            if (k > 0) {
                ps.executeBatch();
                n += k;
            }
        }
        return n;
    }


    /**
     * 分片表名：
     * <ul>
     *     <li>经 ShardingSphere 连接：用【逻辑表名】（如 {@code bt_trade_record}），由 ShardingSphere 按 task_id 路由；</li>
     *     <li>纯 JDBC（CLI）：直接拼物理表 {@code tdx_bt_x.bt_trade_record_y}。</li>
     * </ul>
     */
    public static String shardTable(Connection cn, String prefix, long taskId) {
        if (cn.getClass().getName().contains("ShardingSphere")) {
            return prefix;
        }
        int db = (int) (taskId % 2);
        int tbl = (int) ((taskId / 2) % 100);
        return String.format("tdx_bt_%d.%s_%d", db, prefix, tbl);
    }

}
