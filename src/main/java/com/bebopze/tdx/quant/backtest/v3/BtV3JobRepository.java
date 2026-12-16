package com.bebopze.tdx.quant.backtest.v3;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2V1Engine;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2CondV2;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

/**
 * V3 独立结果表（不兼容 V1/V2 的 bt_task 组合模型）。
 */
@Repository
public class BtV3JobRepository {

    private final DataSource dataSource;

    public BtV3JobRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public void ensureSchema() {
        try (Connection cn = dataSource.getConnection(); Statement st = cn.createStatement()) {
            st.execute("""
                               CREATE TABLE IF NOT EXISTS bt_v3_job (
                                 id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
                                 task_name VARCHAR(255) NOT NULL,
                                 status VARCHAR(20) NOT NULL,
                                 phase VARCHAR(30) NOT NULL DEFAULT 'PREPARING',
                                 dataset_key VARCHAR(255) NOT NULL,
                                 start_date DATE NOT NULL,
                                 end_date DATE NOT NULL,
                                 chunk_size INT NOT NULL,
                                 total_combos BIGINT NOT NULL,
                                 total_chunks INT NOT NULL,
                                 completed_chunks INT NOT NULL DEFAULT 0,
                                 completed_combos BIGINT NOT NULL DEFAULT 0,
                                 threads INT NOT NULL,
                                 top_n INT NOT NULL,
                                 pll_pct DECIMAL(12,4) NOT NULL,
                                 pll_mode TINYINT NOT NULL,
                                 pause_requested TINYINT NOT NULL DEFAULT 0,
                                 current_chunk INT NOT NULL DEFAULT -1,
                                 current_day INT NOT NULL DEFAULT 0,
                                 error_message TEXT,
                                 request_json LONGTEXT NOT NULL,
                                 created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                                 started_at DATETIME,
                                 paused_at DATETIME,
                                 finished_at DATETIME,
                                 updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                                 PRIMARY KEY (id),
                                 KEY idx_bt_v3_job_status (status)
                               ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                               """
            );
            st.execute("""
                               CREATE TABLE IF NOT EXISTS bt_v3_job_chunk (
                                 job_id BIGINT UNSIGNED NOT NULL,
                                 chunk_id INT NOT NULL,
                                 combo_start INT NOT NULL,
                                 combo_end INT NOT NULL,
                                 status VARCHAR(20) NOT NULL,
                                 processed_combos INT NOT NULL DEFAULT 0,
                                 started_at DATETIME,
                                 finished_at DATETIME,
                                 error_message VARCHAR(1000),
                                 PRIMARY KEY (job_id, chunk_id)
                               ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                               """
            );
            st.execute("""
                               CREATE TABLE IF NOT EXISTS bt_v3_combo_result (
                                 job_id BIGINT UNSIGNED NOT NULL,
                                 combo_id BIGINT UNSIGNED NOT NULL,
                                 combo_mask BIGINT UNSIGNED NOT NULL,
                                 total_return_pct DOUBLE NOT NULL,
                                 annual_return_pct DOUBLE NOT NULL,
                                 max_drawdown_pct DOUBLE NOT NULL,
                                 sharpe DOUBLE NOT NULL,
                                 win_pct DOUBLE NOT NULL,
                                 profit_factor DOUBLE NOT NULL,
                                 trades INT NOT NULL,
                                 holding_days INT NOT NULL,
                                 final_nav DOUBLE NOT NULL,
                                 total_trade_amount DOUBLE NOT NULL,
                                 days INT NOT NULL,
                                 fail_fast TINYINT NOT NULL,
                                 last_day_idx INT NOT NULL,
                                 signal_count INT NOT NULL,
                                 candidate_count INT NOT NULL,
                                 avg_position_pct DOUBLE NOT NULL,
                                 profit_days_pct DOUBLE NOT NULL,
                                 draw_days_pct DOUBLE NOT NULL,
                                 loss_days_pct DOUBLE NOT NULL,
                                 hold_pos_days_pct DOUBLE NOT NULL,
                                 avg_pos_when_hold_pct DOUBLE NOT NULL,
                                 PRIMARY KEY (job_id, combo_id),
                                 KEY idx_bt_v3_result_return (job_id, total_return_pct)
                               ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                               """
            );

            st.execute("""
                               CREATE TABLE IF NOT EXISTS bt_v3_top_task (
                                 job_id BIGINT UNSIGNED NOT NULL,
                                 combo_id BIGINT UNSIGNED NOT NULL,
                                 task_id BIGINT UNSIGNED NOT NULL,
                                 status VARCHAR(20) NOT NULL,
                                 updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                                 PRIMARY KEY (job_id, combo_id),
                                 KEY idx_bt_v3_top_task (task_id)
                               ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                               """
            );

            st.execute("""
                               CREATE TABLE IF NOT EXISTS bt_v3_job_incident (
                                 id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
                                 job_id BIGINT UNSIGNED NOT NULL,
                                 type VARCHAR(20) NOT NULL,
                                 start_time DATETIME NOT NULL,
                                 end_time DATETIME,
                                 resolved_at DATETIME,
                                 reason VARCHAR(500),
                                 detail VARCHAR(1000),
                                 created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                                 PRIMARY KEY (id),
                                 KEY idx_bt_v3_incident_job (job_id, id)
                               ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                               """
            );
            st.execute("""
                               CREATE TABLE IF NOT EXISTS bt_v3_job_heartbeat (
                                 job_id BIGINT UNSIGNED NOT NULL,
                                 heartbeat_at DATETIME NOT NULL,
                                 PRIMARY KEY (job_id)
                               ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                               """
            );
        } catch (Exception e) {
            throw new IllegalStateException("V3 schema 初始化失败: " + e.getMessage(), e);
        }
    }

    public long createJob(BtV3CreateRequest req, String datasetKey, LocalDate start, LocalDate end,
                          long totalCombos, int totalChunks) {
        ensureSchema();
        String sql = "INSERT INTO bt_v3_job(task_name,status,phase,dataset_key,start_date,end_date,chunk_size,"
                + "total_combos,total_chunks,threads,top_n,pll_pct,pll_mode,request_json,created_at) "
                + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            int i = 1;
            ps.setString(i++, req.getTaskName());
            ps.setString(i++, "QUEUED");
            ps.setString(i++, "PREPARING");
            ps.setString(i++, datasetKey);
            ps.setDate(i++, java.sql.Date.valueOf(start));
            ps.setDate(i++, java.sql.Date.valueOf(end));
            ps.setInt(i++, req.getChunkSize());
            ps.setLong(i++, totalCombos);
            ps.setInt(i++, totalChunks);
            ps.setInt(i++, req.getThreads());
            ps.setInt(i++, req.getTopN());
            ps.setDouble(i++, req.getPllPct());
            ps.setInt(i++, req.getPllMode());
            ps.setString(i++, JSON.toJSONString(req));
            ps.setObject(i, LocalDateTime.now());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (!rs.next()) throw new IllegalStateException("无法获取 V3 job id");
                return rs.getLong(1);
            }
        } catch (Exception e) {
            throw new IllegalStateException("创建 V3 job 失败: " + e.getMessage(), e);
        }
    }

    public void createChunks(long jobId, int totalChunks, long totalCombos, int chunkSize) {
        String sql = "INSERT INTO bt_v3_job_chunk(job_id,chunk_id,combo_start,combo_end,status) VALUES(?,?,?,?,?)";
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement(sql)) {
            for (int c = 0; c < totalChunks; c++) {
                int start = c * chunkSize;
                int end = (int) Math.min(totalCombos, (long) start + chunkSize);
                ps.setLong(1, jobId);
                ps.setInt(2, c);
                ps.setInt(3, start);
                ps.setInt(4, end);
                ps.setString(5, "PENDING");
                ps.addBatch();
            }
            ps.executeBatch();
        } catch (Exception e) {
            throw new IllegalStateException("创建 V3 chunks 失败: " + e.getMessage(), e);
        }
    }

    public BtV3JobDTO find(long id) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT * FROM bt_v3_job WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                BtV3JobDTO j = new BtV3JobDTO();
                j.setId(rs.getLong("id"));
                j.setTaskName(rs.getString("task_name"));
                j.setStatus(rs.getString("status"));
                j.setPhase(rs.getString("phase"));
                j.setDatasetKey(rs.getString("dataset_key"));
                j.setStartDate(rs.getObject("start_date", LocalDate.class));
                j.setEndDate(rs.getObject("end_date", LocalDate.class));
                j.setChunkSize(rs.getInt("chunk_size"));
                j.setTotalCombos(rs.getLong("total_combos"));
                j.setTotalChunks(rs.getInt("total_chunks"));
                j.setCompletedChunks(rs.getInt("completed_chunks"));
                j.setCompletedCombos(rs.getLong("completed_combos"));
                j.setThreads(rs.getInt("threads"));
                j.setTopN(rs.getInt("top_n"));
                j.setPllPct(rs.getDouble("pll_pct"));
                j.setPllMode(rs.getInt("pll_mode"));
                j.setPauseRequested(rs.getInt("pause_requested") != 0);
                j.setCurrentChunk(rs.getInt("current_chunk"));
                j.setCurrentDay(rs.getInt("current_day"));
                j.setErrorMessage(rs.getString("error_message"));
                j.setRequestJson(rs.getString("request_json"));
                j.setCreatedAt(rs.getObject("created_at", LocalDateTime.class));
                j.setStartedAt(rs.getObject("started_at", LocalDateTime.class));
                j.setPausedAt(rs.getObject("paused_at", LocalDateTime.class));
                j.setFinishedAt(rs.getObject("finished_at", LocalDateTime.class));
                j.setUpdatedAt(rs.getObject("updated_at", LocalDateTime.class));
                j.setHeartbeatAt(heartbeatAt(id));
                return j;
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询 V3 job 失败: " + e.getMessage(), e);
        }
    }

    public List<BtV3JobDTO> list(int limit) {
        List<BtV3JobDTO> out = new ArrayList<>();
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT id FROM bt_v3_job ORDER BY id DESC LIMIT ?")) {
            ps.setInt(1, Math.max(1, Math.min(limit, 200)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(find(rs.getLong(1)));
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询 V3 jobs 失败: " + e.getMessage(), e);
        }
        return out;
    }

    public List<int[]> pendingChunks(long jobId) {
        List<int[]> out = new ArrayList<>();
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement(
                     "SELECT chunk_id,combo_start,combo_end FROM bt_v3_job_chunk "
                             + "WHERE job_id=? AND status<>'COMPLETED' ORDER BY chunk_id")) {
            ps.setLong(1, jobId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(new int[]{rs.getInt(1), rs.getInt(2), rs.getInt(3)});
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询 pending chunks 失败: " + e.getMessage(), e);
        }
        return out;
    }

    public void updateJobStatus(long jobId, String status, String phase) {
        exec("UPDATE bt_v3_job SET status=?, phase=?, updated_at=NOW() WHERE id=?",
             ps -> {
                 ps.setString(1, status);
                 ps.setString(2, phase);
                 ps.setLong(3, jobId);
             });
    }

    public void markRunning(long jobId) {
        exec("UPDATE bt_v3_job SET status='RUNNING', phase='RUNNING', started_at=COALESCE(started_at,NOW()), "
                     + "pause_requested=0, error_message=NULL, updated_at=NOW() WHERE id=?", ps -> ps.setLong(1, jobId));
        heartbeat(jobId);
    }

    public void requestPause(long jobId) {
        exec("UPDATE bt_v3_job SET pause_requested=1, status=CASE WHEN status='QUEUED' THEN 'PAUSED' ELSE 'PAUSING' END, "
                     + "updated_at=NOW() WHERE id=? AND status IN ('QUEUED','RUNNING','PAUSING')", ps -> ps.setLong(1, jobId));
    }


    public void resetPause(long jobId) {
        exec("UPDATE bt_v3_job SET pause_requested=0, updated_at=NOW() WHERE id=?", ps -> ps.setLong(1, jobId));
    }

    public boolean pauseRequested(long jobId) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT pause_requested FROM bt_v3_job WHERE id=?")) {
            ps.setLong(1, jobId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) != 0;
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public void markPaused(long jobId) {
        openIncident(jobId, "PAUSED", LocalDateTime.now(), null, "用户暂停；当前 chunk 完成后停止", "等待恢复");
        exec("UPDATE bt_v3_job SET status='PAUSED', phase='PAUSED', paused_at=NOW(), pause_requested=0, updated_at=NOW() WHERE id=?",
             ps -> ps.setLong(1, jobId));
        heartbeat(jobId);
    }

    public void markCompleted(long jobId) {
        resolveOpenIncidents(jobId);
        exec("UPDATE bt_v3_job SET status='COMPLETED', phase='DONE', completed_chunks=total_chunks, "
                     + "completed_combos=total_combos, finished_at=NOW(), updated_at=NOW() WHERE id=?",
             ps -> ps.setLong(1, jobId));
        heartbeat(jobId);
    }

    public void markFailed(long jobId, String message) {
        openIncident(jobId, "FAILED", LocalDateTime.now(), null, "任务执行失败：" + trim(message), "查看 error_message / 日志");
        exec("UPDATE bt_v3_job SET status='FAILED', phase='FAILED', error_message=?, updated_at=NOW() WHERE id=?",
             ps -> {
                 ps.setString(1, trim(message));
                 ps.setLong(2, jobId);
             });
        heartbeat(jobId);
    }

    public void markChunkRunning(long jobId, int chunkId, int comboStart, int comboEnd) {
        exec("UPDATE bt_v3_job_chunk SET status='RUNNING', started_at=NOW(), error_message=NULL "
                     + "WHERE job_id=? AND chunk_id=?", ps -> {
            ps.setLong(1, jobId);
            ps.setInt(2, chunkId);
        });
        exec("UPDATE bt_v3_job SET current_chunk=?, current_day=0, updated_at=NOW() WHERE id=?",
             ps -> {
                 ps.setInt(1, chunkId);
                 ps.setLong(2, jobId);
             });
        heartbeat(jobId);
        exec("UPDATE bt_v3_job_chunk SET combo_start=?, combo_end=? WHERE job_id=? AND chunk_id=?",
             ps -> {
                 ps.setInt(1, comboStart);
                 ps.setInt(2, comboEnd);
                 ps.setLong(3, jobId);
                 ps.setInt(4, chunkId);
             });
    }

    public void markChunkCompleted(long jobId, int chunkId, int processed) {
        exec("UPDATE bt_v3_job_chunk SET status='COMPLETED', processed_combos=?, finished_at=NOW() "
                     + "WHERE job_id=? AND chunk_id=?", ps -> {
            ps.setInt(1, processed);
            ps.setLong(2, jobId);
            ps.setInt(3, chunkId);
        });
        heartbeat(jobId);
    }

    public void markChunkFailed(long jobId, int chunkId, String message) {
        exec("UPDATE bt_v3_job_chunk SET status='FAILED', error_message=?, finished_at=NOW() "
                     + "WHERE job_id=? AND chunk_id=?", ps -> {
            ps.setString(1, trim(message));
            ps.setLong(2, jobId);
            ps.setInt(3, chunkId);
        });
    }

    public void updateCounts(long jobId) {
        exec("UPDATE bt_v3_job SET completed_chunks=(SELECT COUNT(*) FROM bt_v3_job_chunk WHERE job_id=? AND status='COMPLETED'), "
                     + "completed_combos=(SELECT COALESCE(SUM(processed_combos),0) FROM bt_v3_job_chunk WHERE job_id=? AND status='COMPLETED'), "
                     + "updated_at=NOW() WHERE id=?", ps -> {
            ps.setLong(1, jobId);
            ps.setLong(2, jobId);
            ps.setLong(3, jobId);
        });
        heartbeat(jobId);
    }

    public void replaceChunkResults(long jobId, int comboStart, int comboEnd,
                                    List<BtV2V1Engine.ComboResult> results, BtV3ComboSpace.Masks space) {
        String del = "DELETE FROM bt_v3_combo_result WHERE job_id=? AND combo_id>=? AND combo_id<?";
        String sql = "INSERT INTO bt_v3_combo_result(job_id,combo_id,combo_mask,total_return_pct,annual_return_pct,"
                + "max_drawdown_pct,sharpe,win_pct,profit_factor,trades,holding_days,final_nav,total_trade_amount,days,"
                + "fail_fast,last_day_idx,signal_count,candidate_count,avg_position_pct,profit_days_pct,draw_days_pct,"
                + "loss_days_pct,hold_pos_days_pct,avg_pos_when_hold_pct) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (Connection cn = dataSource.getConnection()) {
            cn.setAutoCommit(false);
            try {
                try (PreparedStatement d = cn.prepareStatement(del)) {
                    d.setLong(1, jobId);
                    d.setInt(2, comboStart);
                    d.setInt(3, comboEnd);
                    d.executeUpdate();
                }
                try (PreparedStatement ps = cn.prepareStatement(sql)) {
                    int batch = 0;
                    for (BtV2V1Engine.ComboResult r : results) {
                        int id = Integer.parseInt(r.buyStrategy());
                        int i = 1;
                        ps.setLong(i++, jobId);
                        ps.setLong(i++, id);
                        ps.setLong(i++, space.data[id]);
                        ps.setDouble(i++, r.totalReturnPct());
                        ps.setDouble(i++, r.annualReturnPct());
                        ps.setDouble(i++, r.maxDrawdownPct());
                        ps.setDouble(i++, r.sharpe());
                        ps.setDouble(i++, r.winPct());
                        ps.setDouble(i++, r.profitFactor());
                        ps.setInt(i++, r.trades());
                        ps.setInt(i++, r.holdingDays());
                        ps.setDouble(i++, r.finalNav());
                        ps.setDouble(i++, r.totalTradeAmount());
                        ps.setInt(i++, r.days());
                        ps.setInt(i++, r.failFast() ? 1 : 0);
                        ps.setInt(i++, r.lastDayIdx());
                        ps.setInt(i++, r.signalCount());
                        ps.setInt(i++, r.candidateCount());
                        ps.setDouble(i++, r.avgPositionPct());
                        ps.setDouble(i++, r.profitDaysPct());
                        ps.setDouble(i++, r.drawDaysPct());
                        ps.setDouble(i++, r.lossDaysPct());
                        ps.setDouble(i++, r.holdPosDaysPct());
                        ps.setDouble(i++, r.avgPosWhenHoldPct());
                        ps.addBatch();
                        if (++batch >= 5000) {
                            ps.executeBatch();
                            batch = 0;
                        }
                    }
                    if (batch > 0) ps.executeBatch();
                }
                cn.commit();
            } catch (Exception e) {
                cn.rollback();
                throw e;
            } finally {
                cn.setAutoCommit(true);
            }
        } catch (Exception e) {
            throw new IllegalStateException("写入 V3 chunk 结果失败: " + e.getMessage(), e);
        }
    }

    private interface Binder {
        void bind(PreparedStatement ps) throws Exception;
    }

    private void exec(String sql, Binder binder) {
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            binder.bind(ps);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("V3 SQL 失败: " + e.getMessage() + " | " + sql, e);
        }
    }

    public long countResults(long jobId, String keyword, Double minReturn, Double maxReturn,
                             Integer failFastFlag, List<Long> comboIds) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM bt_v3_combo_result r WHERE r.job_id=?");
        List<Object> args = new ArrayList<>();
        args.add(jobId);
        List<Long> keywordIds = keywordComboIds(keyword);
        if (keywordIds != null) {
            comboIds = intersect(comboIds, keywordIds);
            keyword = null;
        }
        appendResultFilters(sql, args, keyword, minReturn, maxReturn, failFastFlag, comboIds);
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql.toString())) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (Exception e) {
            throw new IllegalStateException("统计 V3 结果失败: " + e.getMessage(), e);
        }
    }

    public List<BtV3ResultDTO> results(long jobId, int page, int size, String sort, boolean asc,
                                       String keyword, Double minReturn, Double maxReturn,
                                       Integer failFastFlag, List<Long> comboIds) {
        String key = sort == null ? "" : sort;
        String col = switch (key) {
            case "annualReturn", "annualReturnPct" -> "r.annual_return_pct";
            case "maxDrawdown", "maxDrawdownPct" -> "r.max_drawdown_pct";
            case "sharpe", "sharpeRatio" -> "r.sharpe";
            case "winPct" -> "r.win_pct";
            case "profitFactor" -> "r.profit_factor";
            case "trades", "totalTrades" -> "r.trades";
            case "comboId" -> "r.combo_id";
            case "holdingDays" -> "r.holding_days";
            case "days", "totalDays" -> "r.days";
            case "finalNav" -> "r.final_nav";
            case "finalCapital" -> "r.final_nav";
            case "totalTradeAmount" -> "r.total_trade_amount";
            case "failFastFlag" -> "r.fail_fast";
            case "avgPosPct" -> "r.avg_position_pct";
            case "avgPosWhenHoldPct" -> "r.avg_pos_when_hold_pct";
            case "profitDaysPct" -> "r.profit_days_pct";
            case "drawDaysPct" -> "r.draw_days_pct";
            case "lossDaysPct" -> "r.loss_days_pct";
            case "holdPosDaysPct" -> "r.hold_pos_days_pct";
            case "clearPosDaysPct" -> "(100 - r.hold_pos_days_pct)";
            case "id", "taskId" -> "t.id";
            case "batchNo" -> "t.batch_no";
            case "gmtCreate" -> "t.gmt_create";
            default -> "r.total_return_pct";
        };
        boolean taskSort = "id".equals(key) || "taskId".equals(key) || "batchNo".equals(key) || "gmtCreate".equals(key);
        // 默认按 total_return_pct 排序，走 idx_bt_v3_result_return(job_id,total_return_pct)；
        // 只有按任务字段排序时才关联 TOP/bt_task，避免默认排序被额外关联拖慢。
        String join = taskSort
                ? " LEFT JOIN bt_v3_top_task tt ON tt.job_id=r.job_id AND tt.combo_id=r.combo_id"
                + " LEFT JOIN bt_task t ON t.id=tt.task_id"
                : "";
        StringBuilder sql = new StringBuilder("SELECT r.combo_id,r.combo_mask,r.total_return_pct,r.annual_return_pct,"
                                                      + "r.max_drawdown_pct,r.sharpe,r.win_pct,r.profit_factor,r.trades,r.holding_days,r.final_nav,r.days,"
                                                      + "r.total_trade_amount,r.fail_fast,r.avg_position_pct,r.profit_days_pct,r.draw_days_pct,"
                                                      + "r.loss_days_pct,r.hold_pos_days_pct,r.avg_pos_when_hold_pct "
                                                      + "FROM bt_v3_combo_result r" + join + " WHERE r.job_id=?");
        List<Object> args = new ArrayList<>();
        args.add(jobId);
        List<Long> keywordIds = keywordComboIds(keyword);
        if (keywordIds != null) {
            comboIds = intersect(comboIds, keywordIds);
            keyword = null;
        }
        appendResultFilters(sql, args, keyword, minReturn, maxReturn, failFastFlag, comboIds);
        sql.append(" ORDER BY ").append(col).append(asc ? " ASC" : " DESC").append(" LIMIT ? OFFSET ?");
        args.add(size);
        args.add(Math.max(0, page - 1) * size);
        List<BtV3ResultDTO> out = new ArrayList<>();
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql.toString())) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BtV3ResultDTO x = new BtV3ResultDTO();
                    x.setComboId(rs.getLong("combo_id"));
                    x.setComboMask(rs.getLong("combo_mask"));
                    x.setConditions(BtV3ComboSpace.comboName(x.getComboMask()));
                    x.setTotalReturnPct(rs.getDouble("total_return_pct"));
                    x.setAnnualReturnPct(rs.getDouble("annual_return_pct"));
                    x.setMaxDrawdownPct(rs.getDouble("max_drawdown_pct"));
                    x.setSharpe(rs.getDouble("sharpe"));
                    x.setWinPct(rs.getDouble("win_pct"));
                    x.setProfitFactor(rs.getDouble("profit_factor"));
                    x.setTrades(rs.getInt("trades"));
                    x.setHoldingDays(rs.getInt("holding_days"));
                    x.setFinalNav(rs.getDouble("final_nav"));
                    x.setDays(rs.getInt("days"));
                    x.setTotalTradeAmount(rs.getDouble("total_trade_amount"));
                    x.setFailFastFlag(rs.getInt("fail_fast"));
                    x.setProfitDaysPct(rs.getDouble("profit_days_pct"));
                    x.setDrawDaysPct(rs.getDouble("draw_days_pct"));
                    x.setLossDaysPct(rs.getDouble("loss_days_pct"));
                    x.setHoldPosDaysPct(rs.getDouble("hold_pos_days_pct"));
                    x.setClearPosDaysPct(Math.max(0, 100 - rs.getDouble("hold_pos_days_pct")));
                    x.setAvgPosWhenHoldPct(rs.getDouble("avg_pos_when_hold_pct"));
                    x.setAvgPosPct(rs.getDouble("avg_position_pct"));
                    x.setTotalTrades(x.getTrades());
                    x.setTotalDays(x.getDays());
                    x.setSharpeRatio(x.getSharpe());
                    out.add(x);
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询 V3 结果失败: " + e.getMessage(), e);
        }
        attachTopTaskIds(jobId, out);
        return out;
    }

    private void attachTopTaskIds(long jobId, List<BtV3ResultDTO> rows) {
        if (rows.isEmpty()) return;
        StringJoiner joiner = new StringJoiner(",");
        for (BtV3ResultDTO r : rows) joiner.add("?");
        String sql = "SELECT combo_id,task_id FROM bt_v3_top_task WHERE job_id=? AND combo_id IN (" + joiner + ")";
        java.util.Map<Long, Long> map = new java.util.HashMap<>();
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setLong(1, jobId);
            for (int i = 0; i < rows.size(); i++) ps.setLong(i + 2, rows.get(i).getComboId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) map.put(rs.getLong(1), rs.getLong(2));
            }
        } catch (Exception e) {
            throw new IllegalStateException("补齐 TOP taskId 失败: " + e.getMessage(), e);
        }
        for (BtV3ResultDTO r : rows) r.setTaskId(map.get(r.getComboId()));
    }

    /**
     * TOP N 明细任务按 bt_task 字段过滤，返回匹配的 combo_id；未生成 task 的组合不参与 batch/status 过滤。
     */
    public List<Long> comboIdsByTaskFilter(long jobId, Integer batchNo, Integer status) {
        StringBuilder sql = new StringBuilder("SELECT tt.combo_id FROM bt_v3_top_task tt JOIN bt_task t ON t.id=tt.task_id WHERE tt.job_id=?");
        List<Object> args = new ArrayList<>();
        args.add(jobId);
        if (batchNo != null) {
            sql.append(" AND t.batch_no=?");
            args.add(batchNo);
        }
        if (status != null) {
            sql.append(" AND t.status=?");
            args.add(status);
        }
        List<Long> ids = new ArrayList<>();
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql.toString())) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) ids.add(rs.getLong(1));
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询 TOP 任务过滤条件失败: " + e.getMessage(), e);
        }
        return ids;
    }

    /**
     * 多条件完整策略串优先转成少量 combo_id 白名单，避免 14.7m 行多重位图扫描。
     * 无法确定唯一条件集合（模糊/多别名/结果过多）时返回 null，回退原 SQL 位图过滤。
     */
    private static List<Long> keywordComboIds(String keyword) {
        if (keyword == null || keyword.isBlank()) return null;
        String[] tokens = keyword.trim().split("[,，;；\\s]+");
        long required = 0L;
        int n = 0;
        for (String token : tokens) {
            if (token == null || token.isBlank()) continue;
            String kw = token.toLowerCase();
            long bits = 0L;
            for (java.util.Map.Entry<String, Integer> e : BtV2CondV2.BUY_BIT.entrySet()) {
                if (e.getKey().toLowerCase().contains(kw)) bits |= 1L << e.getValue();
            }
            if (bits == 0L) return List.of();
            if (Long.bitCount(bits) != 1) return null;
            required |= bits;
            n++;
        }
        if (n == 0) return null;
        return BtV3ComboSpace.comboIdsContaining(required, 5_000);
    }

    private static List<Long> intersect(List<Long> a, List<Long> b) {
        if (a == null) return b;
        if (b == null) return a;
        java.util.Set<Long> set = new java.util.HashSet<>(a);
        set.retainAll(b);
        return new ArrayList<>(set);
    }

    private static void appendResultFilters(StringBuilder sql, List<Object> args,
                                            String keyword, Double minReturn, Double maxReturn,
                                            Integer failFastFlag, List<Long> comboIds) {
        if (comboIds != null) {
            if (comboIds.isEmpty()) {
                sql.append(" AND 1=0");
            } else {
                sql.append(" AND r.combo_id IN (");
                for (int i = 0; i < comboIds.size(); i++) {
                    if (i > 0) sql.append(',');
                    sql.append('?');
                    args.add(comboIds.get(i));
                }
                sql.append(')');
            }
        }
        if (keyword != null && !keyword.isBlank()) {
            // 支持完整 B 策略串：C_MA5_偏离率<3,XZZB,MA120多,上SSF,N60日新高,大均线多头
            // 以逗号/分号/空白拆分，多个条件按 AND 匹配；单个关键词仍按 OR 匹配包含它的别名。
            String[] tokens = keyword.trim().split("[,，;；\\s]+");
            for (String token : tokens) {
                if (token == null || token.isBlank()) continue;
                String kw = token.toLowerCase();
                long tokenBits = 0L;
                for (java.util.Map.Entry<String, Integer> e : BtV2CondV2.BUY_BIT.entrySet()) {
                    if (e.getKey().toLowerCase().contains(kw)) tokenBits |= 1L << e.getValue();
                }
                if (tokenBits == 0L) {
                    // 任意一个条件无法识别：整条完整策略不可能匹配。
                    sql.append(" AND 1=0");
                    return;
                }
                sql.append(" AND (r.combo_mask & ?) <> 0");
                args.add(tokenBits);
            }
        }
        if (minReturn != null) {
            sql.append(" AND r.total_return_pct >= ?");
            args.add(minReturn);
        }
        if (maxReturn != null) {
            sql.append(" AND r.total_return_pct <= ?");
            args.add(maxReturn);
        }
        if (failFastFlag != null) {
            sql.append(" AND r.fail_fast = ?");
            args.add(failFastFlag);
        }
    }

    private static void bind(PreparedStatement ps, List<Object> args) throws Exception {
        for (int i = 0; i < args.size(); i++) ps.setObject(i + 1, args.get(i));
    }

    public void heartbeat(long jobId) {
        String sql = "INSERT INTO bt_v3_job_heartbeat(job_id,heartbeat_at) VALUES(?,NOW()) "
                + "ON DUPLICATE KEY UPDATE heartbeat_at=NOW()";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setLong(1, jobId);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("更新 V3 心跳失败: " + e.getMessage(), e);
        }
        exec("UPDATE bt_v3_job SET updated_at=NOW() WHERE id=?", ps -> ps.setLong(1, jobId));
    }

    private LocalDateTime heartbeatAt(long jobId) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT heartbeat_at FROM bt_v3_job_heartbeat WHERE job_id=?")) {
            ps.setLong(1, jobId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getObject(1, LocalDateTime.class) : null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    public void recoverInterruptedJobs() {
        ensureSchema();
        List<Long> ids = new ArrayList<>();
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement(
                     "SELECT id FROM bt_v3_job WHERE status IN ('RUNNING','PAUSING','RESUMING','TOP_DETAILS')")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) ids.add(rs.getLong(1));
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询中断任务失败: " + e.getMessage(), e);
        }
        for (Long id : ids) {
            BtV3JobDTO j = find(id);
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime start = j.getHeartbeatAt() != null ? j.getHeartbeatAt()
                    : (j.getUpdatedAt() != null ? j.getUpdatedAt() : now);
            String detail = "phase=" + j.getPhase() + ", currentChunk=" + j.getCurrentChunk()
                    + ", completedChunks=" + j.getCompletedChunks() + "/" + j.getTotalChunks();
            openIncident(id, "INTERRUPTED", start, now,
                         "应用进程重启或异常退出，worker 心跳丢失", detail);
            exec("UPDATE bt_v3_job SET status='INTERRUPTED', phase='INTERRUPTED', pause_requested=0, "
                         + "error_message='任务进程中断，已保留断点；请点击恢复执行', updated_at=NOW() WHERE id=?",
                 ps -> ps.setLong(1, id));
        }
    }

    public void openIncident(long jobId, String type, LocalDateTime start, LocalDateTime end,
                             String reason, String detail) {
        String sql = "INSERT INTO bt_v3_job_incident(job_id,type,start_time,end_time,reason,detail) VALUES(?,?,?,?,?,?)";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setLong(1, jobId);
            ps.setString(2, type);
            ps.setObject(3, start);
            ps.setObject(4, end);
            ps.setString(5, trim(reason));
            ps.setString(6, trim(detail));
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("写入 V3 事件失败: " + e.getMessage(), e);
        }
    }

    public void resolveOpenIncidents(long jobId) {
        exec("UPDATE bt_v3_job_incident SET resolved_at=NOW(), end_time=COALESCE(end_time,NOW()) "
                     + "WHERE job_id=? AND resolved_at IS NULL", ps -> ps.setLong(1, jobId));
    }

    public List<BtV3JobIncidentDTO> incidents(long jobId) {
        List<BtV3JobIncidentDTO> out = new ArrayList<>();
        String sql = "SELECT id,job_id,type,start_time,end_time,resolved_at,reason,detail FROM bt_v3_job_incident "
                + "WHERE job_id=? ORDER BY id DESC LIMIT 50";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setLong(1, jobId);
            try (ResultSet rs = ps.executeQuery()) {
                LocalDateTime now = LocalDateTime.now();
                while (rs.next()) {
                    BtV3JobIncidentDTO x = new BtV3JobIncidentDTO();
                    x.setId(rs.getLong("id"));
                    x.setJobId(rs.getLong("job_id"));
                    x.setType(rs.getString("type"));
                    x.setTypeLabel(switch (x.getType()) {
                        case "PAUSED" -> "用户暂停";
                        case "INTERRUPTED" -> "进程中断";
                        case "FAILED" -> "执行失败";
                        default -> x.getType();
                    });
                    x.setStartTime(rs.getObject("start_time", LocalDateTime.class));
                    x.setEndTime(rs.getObject("end_time", LocalDateTime.class));
                    x.setResolvedAt(rs.getObject("resolved_at", LocalDateTime.class));
                    x.setReason(rs.getString("reason"));
                    x.setDetail(rs.getString("detail"));
                    LocalDateTime till = x.getResolvedAt() != null ? x.getResolvedAt()
                            : (x.getEndTime() != null ? x.getEndTime() : now);
                    if (x.getStartTime() != null) {
                        x.setDurationMs(java.time.Duration.between(x.getStartTime(), till).toMillis());
                    }
                    out.add(x);
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询 V3 事件失败: " + e.getMessage(), e);
        }
        return out;
    }

    private static String trim(String s) {
        if (s == null) return null;
        return s.length() > 1000 ? s.substring(0, 1000) : s;
    }

    public List<BtV3TopCombo> topCombos(long jobId, int topN) {
        List<BtV3TopCombo> out = new ArrayList<>();
        if (topN <= 0) return out;
        String sql = "SELECT combo_id,combo_mask,total_return_pct,annual_return_pct,max_drawdown_pct,sharpe,win_pct,"
                + "profit_factor,trades,holding_days,final_nav,total_trade_amount,days,fail_fast,last_day_idx,"
                + "signal_count,candidate_count,avg_position_pct,profit_days_pct,draw_days_pct,loss_days_pct,"
                + "hold_pos_days_pct,avg_pos_when_hold_pct FROM bt_v3_combo_result WHERE job_id=? "
                + "ORDER BY total_return_pct DESC, combo_id LIMIT ?";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setLong(1, jobId);
            ps.setInt(2, topN);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BtV3TopCombo x = new BtV3TopCombo();
                    x.setComboId(rs.getLong("combo_id"));
                    x.setComboMask(rs.getLong("combo_mask"));
                    x.setTotalReturnPct(rs.getDouble("total_return_pct"));
                    x.setAnnualReturnPct(rs.getDouble("annual_return_pct"));
                    x.setMaxDrawdownPct(rs.getDouble("max_drawdown_pct"));
                    x.setSharpe(rs.getDouble("sharpe"));
                    x.setWinPct(rs.getDouble("win_pct"));
                    x.setProfitFactor(rs.getDouble("profit_factor"));
                    x.setTrades(rs.getInt("trades"));
                    x.setHoldingDays(rs.getInt("holding_days"));
                    x.setFinalNav(rs.getDouble("final_nav"));
                    x.setTotalTradeAmount(rs.getDouble("total_trade_amount"));
                    x.setDays(rs.getInt("days"));
                    x.setFailFast(rs.getInt("fail_fast") != 0);
                    x.setLastDayIdx(rs.getInt("last_day_idx"));
                    x.setSignalCount(rs.getInt("signal_count"));
                    x.setCandidateCount(rs.getInt("candidate_count"));
                    x.setAvgPositionPct(rs.getDouble("avg_position_pct"));
                    x.setProfitDaysPct(rs.getDouble("profit_days_pct"));
                    x.setDrawDaysPct(rs.getDouble("draw_days_pct"));
                    x.setLossDaysPct(rs.getDouble("loss_days_pct"));
                    x.setHoldPosDaysPct(rs.getDouble("hold_pos_days_pct"));
                    x.setAvgPosWhenHoldPct(rs.getDouble("avg_pos_when_hold_pct"));
                    out.add(x);
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询 TOP 组合失败: " + e.getMessage(), e);
        }
        return out;
    }

    public Long topTaskId(long jobId, long comboId) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement(
                     "SELECT task_id FROM bt_v3_top_task WHERE job_id=? AND combo_id=?")) {
            ps.setLong(1, jobId);
            ps.setLong(2, comboId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public String topTaskStatus(long jobId, long comboId) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement(
                     "SELECT status FROM bt_v3_top_task WHERE job_id=? AND combo_id=?")) {
            ps.setLong(1, jobId);
            ps.setLong(2, comboId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public void saveTopTask(long jobId, long comboId, long taskId, String status) {
        ensureSchema();
        exec("INSERT INTO bt_v3_top_task(job_id,combo_id,task_id,status,updated_at) VALUES(?,?,?,?,NOW()) "
                     + "ON DUPLICATE KEY UPDATE task_id=VALUES(task_id), status=VALUES(status), updated_at=NOW()",
             ps -> {
                 ps.setLong(1, jobId);
                 ps.setLong(2, comboId);
                 ps.setLong(3, taskId);
                 ps.setString(4, status);
             });
    }


    public List<BtV3ChunkDTO> chunks(long jobId) {
        List<BtV3ChunkDTO> out = new ArrayList<>();
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT * FROM bt_v3_job_chunk WHERE job_id=? ORDER BY chunk_id")) {
            ps.setLong(1, jobId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BtV3ChunkDTO c = new BtV3ChunkDTO();
                    c.setJobId(rs.getLong("job_id"));
                    c.setChunkId(rs.getInt("chunk_id"));
                    c.setComboStart(rs.getInt("combo_start"));
                    c.setComboEnd(rs.getInt("combo_end"));
                    c.setStatus(rs.getString("status"));
                    c.setProcessedCombos(rs.getInt("processed_combos"));
                    c.setStartedAt(rs.getObject("started_at", LocalDateTime.class));
                    c.setFinishedAt(rs.getObject("finished_at", LocalDateTime.class));
                    c.setErrorMessage(rs.getString("error_message"));
                    out.add(c);
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询 V3 chunks 失败: " + e.getMessage(), e);
        }
        return out;
    }

    public List<BtV3TopTaskDTO> topTasks(long jobId) {
        List<BtV3TopTaskDTO> out = new ArrayList<>();
        String sql = "SELECT t.task_id,t.combo_id,r.combo_mask,t.status,r.total_return_pct,r.annual_return_pct,"
                + "r.max_drawdown_pct,r.trades FROM bt_v3_top_task t "
                + "LEFT JOIN bt_v3_combo_result r ON r.job_id=t.job_id AND r.combo_id=t.combo_id "
                + "WHERE t.job_id=? ORDER BY r.total_return_pct DESC, t.combo_id";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setLong(1, jobId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BtV3TopTaskDTO x = new BtV3TopTaskDTO();
                    x.setTaskId(rs.getLong("task_id"));
                    x.setComboId(rs.getLong("combo_id"));
                    x.setComboMask(rs.getLong("combo_mask"));
                    x.setStatus(rs.getString("status"));
                    x.setTotalReturnPct(rs.getDouble("total_return_pct"));
                    x.setAnnualReturnPct(rs.getDouble("annual_return_pct"));
                    x.setMaxDrawdownPct(rs.getDouble("max_drawdown_pct"));
                    x.setTrades(rs.getInt("trades"));
                    x.setConditions(BtV3ComboSpace.comboName(x.getComboMask()));
                    out.add(x);
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询 V3 TOP 任务失败: " + e.getMessage(), e);
        }
        return out;
    }

    public void deleteTaskDetails(long taskId) {
        try (Connection cn = dataSource.getConnection()) {
            try (PreparedStatement ps = cn.prepareStatement("DELETE FROM bt_daily_return WHERE task_id=?")) {
                ps.setLong(1, taskId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = cn.prepareStatement("DELETE FROM bt_trade_record WHERE task_id=?")) {
                ps.setLong(1, taskId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = cn.prepareStatement("DELETE FROM bt_position_record WHERE task_id=?")) {
                ps.setLong(1, taskId);
                ps.executeUpdate();
            }
        } catch (Exception e) {
            throw new IllegalStateException("删除 TOP 明细失败: " + e.getMessage(), e);
        }
    }
}