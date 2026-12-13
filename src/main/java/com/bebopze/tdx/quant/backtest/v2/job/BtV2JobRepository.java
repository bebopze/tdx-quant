package com.bebopze.tdx.quant.backtest.v2.job;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;


/**
 * V2 任务/日志持久化（纯 JDBC，避免为运维表引入额外 Mapper）。
 */
@Repository
public class BtV2JobRepository {


    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final AtomicLong SEQ = new AtomicLong(System.currentTimeMillis() % 100000);


    private final JdbcTemplate jdbc;

    public BtV2JobRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }


    public long insert(String taskName, String datasetKey, String configJson, int totalCombos, String creator) {
        String jobNo = "JOB" + LocalDateTime.now().format(NO_FMT) + String.format("%04d", SEQ.incrementAndGet() % 10000);
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(cn -> {
            PreparedStatement ps = cn.prepareStatement(
                    "INSERT INTO bt_v2_job(job_no,task_name,status,phase,progress,dataset_key,config_json,total_combos,processed_combos,creator) "
                            + "VALUES(?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, jobNo);
            ps.setString(2, taskName);
            ps.setString(3, "QUEUED");
            ps.setString(4, "QUEUED");
            ps.setInt(5, 0);
            ps.setString(6, datasetKey);
            ps.setString(7, configJson);
            ps.setInt(8, totalCombos);
            ps.setInt(9, 0);
            ps.setString(10, creator == null ? "system" : creator);
            return ps;
        }, kh);
        Number key = kh.getKey();
        if (key == null) throw new IllegalStateException("bt_v2_job 插入失败");
        return key.longValue();
    }

    public void update(long id, String status, String phase, int progress, int processed, Integer batchNo,
                       String errorMsg, LocalDateTime startedAt, LocalDateTime finishedAt, Long durationMs) {
        jdbc.update("UPDATE bt_v2_job SET status=?, phase=?, progress=?, processed_combos=?, batch_no=?, "
                            + "error_msg=?, started_at=COALESCE(?,started_at), finished_at=?, duration_ms=? WHERE id=?",
                    status, phase, progress, processed, batchNo, errorMsg,
                    startedAt == null ? null : Timestamp.valueOf(startedAt),
                    finishedAt == null ? null : Timestamp.valueOf(finishedAt),
                    durationMs, id);
    }

    public void progress(long id, String phase, int progress, int processed, String message) {
        jdbc.update("UPDATE bt_v2_job SET status='RUNNING', phase=?, progress=?, processed_combos=? WHERE id=?",
                    phase, progress, processed, id);
        appendLog(id, "INFO", phase, message);
    }

    public BtV2JobDTO find(long id) {
        List<BtV2JobDTO> list = jdbc.query(
                "SELECT id,job_no,task_name,status,phase,progress,dataset_key,total_combos,processed_combos,"
                        + "batch_no,error_msg,creator,started_at,finished_at,duration_ms,gmt_create,gmt_modify "
                        + "FROM bt_v2_job WHERE id=?", (rs, i) -> {
                    BtV2JobDTO d = new BtV2JobDTO();
                    d.setId(rs.getLong("id"));
                    d.setJobNo(rs.getString("job_no"));
                    d.setTaskName(rs.getString("task_name"));
                    d.setStatus(rs.getString("status"));
                    d.setPhase(rs.getString("phase"));
                    d.setProgress(rs.getInt("progress"));
                    d.setDatasetKey(rs.getString("dataset_key"));
                    d.setTotalCombos(rs.getInt("total_combos"));
                    d.setProcessedCombos(rs.getInt("processed_combos"));
                    Number batch = (Number) rs.getObject("batch_no");
                    d.setBatchNo(batch == null ? null : batch.intValue());
                    d.setErrorMsg(rs.getString("error_msg"));
                    d.setCreator(rs.getString("creator"));
                    d.setStartedAt(toLdt(rs.getTimestamp("started_at")));
                    d.setFinishedAt(toLdt(rs.getTimestamp("finished_at")));
                    Number dur = (Number) rs.getObject("duration_ms");
                    d.setDurationMs(dur == null ? null : dur.longValue());
                    d.setGmtCreate(toLdt(rs.getTimestamp("gmt_create")));
                    d.setGmtModify(toLdt(rs.getTimestamp("gmt_modify")));
                    return d;
                }, id);
        return list.isEmpty() ? null : list.get(0);
    }

    public String config(long id) {
        List<String> list = jdbc.query("SELECT config_json FROM bt_v2_job WHERE id=?",
                                       (rs, i) -> rs.getString(1), id);
        return list.isEmpty() ? null : list.get(0);
    }

    public void appendLog(long jobId, String level, String phase, String message) {
        jdbc.update("INSERT INTO bt_v2_job_log(job_id,level,phase,message) VALUES(?,?,?,?)",
                    jobId, level == null ? "INFO" : level, phase, truncate(message, 1000));
    }

    public List<BtV2JobLogDTO> logs(long jobId, int limit) {
        return jdbc.query("SELECT id,job_id,log_time,level,phase,message FROM bt_v2_job_log "
                                  + "WHERE job_id=? ORDER BY id ASC LIMIT ?",
                          (rs, i) -> {
                              BtV2JobLogDTO d = new BtV2JobLogDTO();
                              d.setId(rs.getLong("id"));
                              d.setJobId(rs.getLong("job_id"));
                              d.setLogTime(toLdt(rs.getTimestamp("log_time")));
                              d.setLevel(rs.getString("level"));
                              d.setPhase(rs.getString("phase"));
                              d.setMessage(rs.getString("message"));
                              return d;
                          }, jobId, Math.max(1, Math.min(limit, 1000)));
    }

    public List<BtV2JobDTO> recent(int limit) {
        return jdbc.query("SELECT id FROM bt_v2_job ORDER BY id DESC LIMIT ?",
                          (rs, i) -> find(rs.getLong(1)), Math.max(1, Math.min(limit, 100)));
    }

    public List<BtV2JobDTO> page(String status, String keyword, int page, int size) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new java.util.ArrayList<>();
        if (status != null && !status.isBlank()) {
            where.append(" AND status=?");
            args.add(status);
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (job_no LIKE ? OR task_name LIKE ? OR creator LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM bt_v2_job" + where,
                                         Long.class, args.toArray());
        List<Object> pageArgs = new java.util.ArrayList<>(args);
        pageArgs.add(Math.max(0, (page - 1) * size));
        pageArgs.add(size);
        List<Long> ids = jdbc.queryForList("SELECT id FROM bt_v2_job" + where
                                                   + " ORDER BY id DESC LIMIT ?,?", Long.class, pageArgs.toArray());
        return ids.stream().map(this::find).filter(java.util.Objects::nonNull).toList();
    }

    public long count(String status, String keyword) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new java.util.ArrayList<>();
        if (status != null && !status.isBlank()) {
            where.append(" AND status=?");
            args.add(status);
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (job_no LIKE ? OR task_name LIKE ? OR creator LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM bt_v2_job" + where,
                                         Long.class, args.toArray());
        return total == null ? 0 : total;
    }

    /**
     * 优先返回正在执行的 Job；没有执行中的 job 时返回最近一个 Job。
     */
    public BtV2JobDTO findByBatchNo(int batchNo) {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM bt_v2_job WHERE batch_no=? ORDER BY id DESC LIMIT 1", Long.class, batchNo);
        return ids.isEmpty() ? null : find(ids.get(0));
    }

    public BtV2JobDTO current() {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM bt_v2_job WHERE status IN ('QUEUED','RUNNING') ORDER BY id DESC LIMIT 1", Long.class);
        if (!ids.isEmpty()) return find(ids.get(0));
        List<Long> latest = jdbc.queryForList("SELECT id FROM bt_v2_job ORDER BY id DESC LIMIT 1", Long.class);
        return latest.isEmpty() ? null : find(latest.get(0));
    }

    private static LocalDateTime toLdt(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }

    private static String truncate(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(0, n);
    }

}