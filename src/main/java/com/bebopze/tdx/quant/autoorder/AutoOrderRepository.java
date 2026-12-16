package com.bebopze.tdx.quant.autoorder;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.*;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.*;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 自动下单独立表。全部使用 typed DTO，SQL 只在本类。
 */
@Repository
public class AutoOrderRepository {

    private final DataSource dataSource;

    public AutoOrderRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public void ensureSchema() {
        try (Connection cn = dataSource.getConnection(); Statement st = cn.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS ao_plan (
                      id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
                      name VARCHAR(200) NOT NULL,
                      asset_type VARCHAR(20) NOT NULL,
                      side VARCHAR(10) NOT NULL,
                      order_method VARCHAR(30) NOT NULL,
                      mode VARCHAR(20) NOT NULL,
                      account_type VARCHAR(40) NOT NULL,
                      buy_mode VARCHAR(40),
                      enabled TINYINT NOT NULL DEFAULT 0,
                      status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
                      schedule_type VARCHAR(20) NOT NULL DEFAULT 'NONE',
                      schedule_expr VARCHAR(200),
                      timezone VARCHAR(40) NOT NULL DEFAULT 'Asia/Shanghai',
                      trigger_time VARCHAR(10),
                      execution_policy VARCHAR(30) NOT NULL DEFAULT 'PREPARE_THEN_SUBMIT',
                      execution_time VARCHAR(10),
                      effective_from DATE,
                      effective_to DATE,
                      config_json LONGTEXT NOT NULL,
                      next_run_at DATETIME,
                      last_run_at DATETIME,
                      consecutive_failures INT NOT NULL DEFAULT 0,
                      error_message VARCHAR(1000),
                      created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      PRIMARY KEY (id),
                      KEY idx_ao_plan_due (status, enabled, next_run_at),
                      KEY idx_ao_plan_method (order_method, status, enabled)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS ao_job (
                      id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
                      plan_id BIGINT UNSIGNED NOT NULL,
                      plan_name VARCHAR(200) NOT NULL,
                      occurrence_key VARCHAR(200) NOT NULL,
                      asset_type VARCHAR(20) NOT NULL,
                      side VARCHAR(10) NOT NULL,
                      order_method VARCHAR(30) NOT NULL,
                      mode VARCHAR(20) NOT NULL,
                      status VARCHAR(30) NOT NULL,
                      trigger_type VARCHAR(20) NOT NULL,
                      scheduled_at DATETIME,
                      execute_at DATETIME,
                      started_at DATETIME,
                      finished_at DATETIME,
                      baseline_before DECIMAL(20,8),
                      baseline_after DECIMAL(20,8),
                      trigger_price DECIMAL(20,8),
                      grids_crossed INT,
                      target_qty INT,
                      submitted_qty INT NOT NULL DEFAULT 0,
                      error_message VARCHAR(1000),
                      created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      PRIMARY KEY (id),
                      UNIQUE KEY uk_ao_job_occurrence (occurrence_key),
                      KEY idx_ao_job_plan (plan_id, id),
                      KEY idx_ao_job_waiting (status, execute_at),
                      KEY idx_ao_job_created (created_at)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS ao_job_item (
                      id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
                      job_id BIGINT UNSIGNED NOT NULL,
                      plan_id BIGINT UNSIGNED NOT NULL,
                      item_index INT NOT NULL DEFAULT 0,
                      role VARCHAR(40) NOT NULL,
                      finance_type VARCHAR(20) NOT NULL DEFAULT 'NONE',
                      asset_type VARCHAR(20) NOT NULL,
                      side VARCHAR(10) NOT NULL,
                      order_method VARCHAR(30) NOT NULL,
                      code VARCHAR(40) NOT NULL,
                      name VARCHAR(200),
                      contract_code VARCHAR(40),
                      etf_code VARCHAR(40),
                      etf_name VARCHAR(200),
                      trade_type VARCHAR(40),
                      price_type VARCHAR(20),
                      price DECIMAL(20,8),
                      qty INT,
                      available_qty DECIMAL(20,8),
                      order_id VARCHAR(80),
                      status VARCHAR(30) NOT NULL,
                      filled_qty INT NOT NULL DEFAULT 0,
                      avg_fill_price DECIMAL(20,8),
                      error_message VARCHAR(1000),
                      submitted_at DATETIME,
                      verified_at DATETIME,
                      raw_request LONGTEXT,
                      raw_response LONGTEXT,
                      created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      PRIMARY KEY (id),
                      KEY idx_ao_item_job (job_id, item_index),
                      KEY idx_ao_item_plan_created (plan_id, created_at),
                      KEY idx_ao_item_order (order_id)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS ao_event (
                      id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
                      plan_id BIGINT UNSIGNED,
                      job_id BIGINT UNSIGNED,
                      event_type VARCHAR(60) NOT NULL,
                      event_time DATETIME NOT NULL,
                      message VARCHAR(1000),
                      detail LONGTEXT,
                      created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      PRIMARY KEY (id),
                      KEY idx_ao_event_job (job_id, id),
                      KEY idx_ao_event_plan (plan_id, id)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS ao_grid_state (
                      plan_id BIGINT UNSIGNED NOT NULL,
                      baseline DECIMAL(20,8) NOT NULL,
                      sleep_price_high TINYINT NOT NULL DEFAULT 0,
                      sleep_price_low TINYINT NOT NULL DEFAULT 0,
                      sleep_position_max TINYINT NOT NULL DEFAULT 0,
                      sleep_position_min TINYINT NOT NULL DEFAULT 0,
                      pending_buy_qty INT NOT NULL DEFAULT 0,
                      pending_sell_qty INT NOT NULL DEFAULT 0,
                      last_price DECIMAL(20,8),
                      last_quote_at DATETIME,
                      last_trigger_at DATETIME,
                      version BIGINT NOT NULL DEFAULT 0,
                      updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      PRIMARY KEY (plan_id)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS ao_control (
                      id INT NOT NULL,
                      kill_switch TINYINT NOT NULL DEFAULT 1,
                      updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      PRIMARY KEY (id)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS ao_trade_calendar (
                      trade_date DATE NOT NULL,
                      trading TINYINT NOT NULL DEFAULT 1,
                      note VARCHAR(255),
                      updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      PRIMARY KEY (trade_date)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS ao_grid_lock (
                      plan_id BIGINT UNSIGNED NOT NULL,
                      owner VARCHAR(80) NOT NULL,
                      locked_until DATETIME NOT NULL,
                      PRIMARY KEY (plan_id)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                    """);
            st.execute("INSERT IGNORE INTO ao_control(id,kill_switch) VALUES(1,0)");
        } catch (Exception e) {
            throw new IllegalStateException("初始化自动下单表失败: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ plan

    public long createPlan(Plan p) {
        String sql = "INSERT INTO ao_plan(name,asset_type,side,order_method,mode,account_type,buy_mode,enabled,status,"
                + "schedule_type,schedule_expr,timezone,trigger_time,execution_policy,execution_time,effective_from,effective_to,"
                + "config_json,next_run_at,last_run_at,consecutive_failures,error_message,created_at,updated_at) "
                + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            int i = 1;
            ps.setString(i++, p.getName());
            ps.setString(i++, p.getAssetType().name());
            ps.setString(i++, p.getSide().name());
            ps.setString(i++, p.getOrderMethod().name());
            ps.setString(i++, p.getMode().name());
            ps.setString(i++, p.getAccountType());
            ps.setString(i++, p.getBuyMode() == null ? null : p.getBuyMode().name());
            ps.setInt(i++, p.isEnabled() ? 1 : 0);
            ps.setString(i++, p.getStatus().name());
            ps.setString(i++, p.getScheduleType().name());
            ps.setString(i++, p.getScheduleExpr());
            ps.setString(i++, p.getTimezone());
            ps.setString(i++, p.getTriggerTime());
            ps.setString(i++, p.getExecutionPolicy().name());
            ps.setString(i++, p.getExecutionTime());
            ps.setObject(i++, p.getEffectiveFrom());
            ps.setObject(i++, p.getEffectiveTo());
            ps.setString(i++, JSON.toJSONString(p.getConfig()));
            ps.setObject(i++, p.getNextRunAt());
            ps.setObject(i++, p.getLastRunAt());
            ps.setInt(i++, p.getConsecutiveFailures() == null ? 0 : p.getConsecutiveFailures());
            ps.setString(i++, p.getErrorMessage());
            ps.setObject(i++, p.getCreatedAt());
            ps.setObject(i, p.getUpdatedAt());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (!rs.next()) throw new IllegalStateException("无法获取 ao_plan id");
                return rs.getLong(1);
            }
        } catch (Exception e) {
            throw new IllegalStateException("创建自动下单计划失败: " + e.getMessage(), e);
        }
    }

    public void updatePlan(Plan p) {
        String sql = "UPDATE ao_plan SET name=?,asset_type=?,side=?,order_method=?,mode=?,account_type=?,buy_mode=?,"
                + "schedule_type=?,schedule_expr=?,timezone=?,trigger_time=?,execution_policy=?,execution_time=?,"
                + "effective_from=?,effective_to=?,config_json=?,error_message=?,updated_at=NOW() WHERE id=?";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            int i = 1;
            ps.setString(i++, p.getName());
            ps.setString(i++, p.getAssetType().name());
            ps.setString(i++, p.getSide().name());
            ps.setString(i++, p.getOrderMethod().name());
            ps.setString(i++, p.getMode().name());
            ps.setString(i++, p.getAccountType());
            ps.setString(i++, p.getBuyMode() == null ? null : p.getBuyMode().name());
            ps.setString(i++, p.getScheduleType().name());
            ps.setString(i++, p.getScheduleExpr());
            ps.setString(i++, p.getTimezone());
            ps.setString(i++, p.getTriggerTime());
            ps.setString(i++, p.getExecutionPolicy().name());
            ps.setString(i++, p.getExecutionTime());
            ps.setObject(i++, p.getEffectiveFrom());
            ps.setObject(i++, p.getEffectiveTo());
            ps.setString(i++, JSON.toJSONString(p.getConfig()));
            ps.setString(i++, p.getErrorMessage());
            ps.setLong(i, p.getId());
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("更新自动下单计划失败: " + e.getMessage(), e);
        }
    }

    public Plan findPlan(long id) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT * FROM ao_plan WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapPlan(rs) : null;
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询自动下单计划失败: " + e.getMessage(), e);
        }
    }

    public List<Plan> listPlans(int limit) {
        List<Plan> out = new ArrayList<>();
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT * FROM ao_plan ORDER BY id DESC LIMIT ?")) {
            ps.setInt(1, Math.max(1, Math.min(limit, 500)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(mapPlan(rs));
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询自动下单计划列表失败: " + e.getMessage(), e);
        }
        return out;
    }

    public List<Plan> findDuePlans(LocalDateTime now, int limit) {
        List<Plan> out = new ArrayList<>();
        String sql = "SELECT * FROM ao_plan WHERE enabled=1 AND status='ENABLED' AND order_method<>'GRID' "
                + "AND next_run_at IS NOT NULL AND next_run_at<=? ORDER BY next_run_at ASC LIMIT ?";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setObject(1, now);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(mapPlan(rs));
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询到期计划失败: " + e.getMessage(), e);
        }
        return out;
    }

    public List<Plan> findEnabledGridPlans() {
        List<Plan> out = new ArrayList<>();
        String sql = "SELECT * FROM ao_plan WHERE enabled=1 AND status='ENABLED' AND order_method='GRID' ORDER BY id";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) out.add(mapPlan(rs));
        } catch (Exception e) {
            throw new IllegalStateException("查询网格计划失败: " + e.getMessage(), e);
        }
        return out;
    }

    public boolean deletePlanIfNoJobs(long id) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("DELETE FROM ao_plan WHERE id=? AND NOT EXISTS (SELECT 1 FROM ao_job WHERE plan_id=?)")) {
            ps.setLong(1, id); ps.setLong(2, id);
            return ps.executeUpdate() == 1;
        } catch (Exception e) {
            throw new IllegalStateException("删除计划失败: " + e.getMessage(), e);
        }
    }

    public boolean claimPlanNextRun(long id, LocalDateTime expected, LocalDateTime next) {
        String sql = expected == null
                ? "UPDATE ao_plan SET next_run_at=?,last_run_at=NOW(),updated_at=NOW() WHERE id=? AND next_run_at IS NULL"
                : "UPDATE ao_plan SET next_run_at=?,last_run_at=NOW(),updated_at=NOW() WHERE id=? AND next_run_at=?";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setObject(1, next);
            ps.setLong(2, id);
            if (expected != null) ps.setObject(3, expected);
            return ps.executeUpdate() == 1;
        } catch (Exception e) {
            throw new IllegalStateException("抢占计划下次运行失败: " + e.getMessage(), e);
        }
    }

    public void updatePlanState(long id, PlanStatus status, boolean enabled, String error) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("UPDATE ao_plan SET status=?,enabled=?,error_message=?,updated_at=NOW() WHERE id=?")) {
            ps.setString(1, status.name());
            ps.setInt(2, enabled ? 1 : 0);
            ps.setString(3, error);
            ps.setLong(4, id);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("更新计划状态失败: " + e.getMessage(), e);
        }
    }

    public void updatePlanNextRun(long id, LocalDateTime next) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("UPDATE ao_plan SET next_run_at=?,updated_at=NOW() WHERE id=?")) {
            ps.setObject(1, next);
            ps.setLong(2, id);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("更新计划下次运行时间失败: " + e.getMessage(), e);
        }
    }

    public void incrementPlanFailure(long id, int failures, PlanStatus newStatus, boolean enabled, String error) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("UPDATE ao_plan SET consecutive_failures=?,status=?,enabled=?,error_message=?,updated_at=NOW() WHERE id=?")) {
            ps.setInt(1, failures);
            ps.setString(2, newStatus.name());
            ps.setInt(3, enabled ? 1 : 0);
            ps.setString(4, error);
            ps.setLong(5, id);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("更新计划失败计数失败: " + e.getMessage(), e);
        }
    }

    public void resetPlanFailures(long id) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("UPDATE ao_plan SET consecutive_failures=0,updated_at=NOW() WHERE id=?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("重置计划失败计数失败: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ job

    public long createJob(Job j) {
        String sql = "INSERT INTO ao_job(plan_id,plan_name,occurrence_key,asset_type,side,order_method,mode,status,trigger_type,"
                + "scheduled_at,execute_at,started_at,finished_at,baseline_before,baseline_after,trigger_price,grids_crossed,"
                + "target_qty,submitted_qty,error_message,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            int i = 1;
            ps.setLong(i++, j.getPlanId());
            ps.setString(i++, j.getPlanName());
            ps.setString(i++, j.getOccurrenceKey());
            ps.setString(i++, j.getAssetType().name());
            ps.setString(i++, j.getSide().name());
            ps.setString(i++, j.getOrderMethod().name());
            ps.setString(i++, j.getMode().name());
            ps.setString(i++, j.getStatus().name());
            ps.setString(i++, j.getTriggerType().name());
            ps.setObject(i++, j.getScheduledAt());
            ps.setObject(i++, j.getExecuteAt());
            ps.setObject(i++, j.getStartedAt());
            ps.setObject(i++, j.getFinishedAt());
            ps.setObject(i++, j.getBaselineBefore());
            ps.setObject(i++, j.getBaselineAfter());
            ps.setObject(i++, j.getTriggerPrice());
            ps.setObject(i++, j.getGridsCrossed());
            ps.setObject(i++, j.getTargetQty());
            ps.setInt(i++, j.getSubmittedQty() == null ? 0 : j.getSubmittedQty());
            ps.setString(i++, j.getErrorMessage());
            ps.setObject(i++, j.getCreatedAt());
            ps.setObject(i, j.getUpdatedAt());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (!rs.next()) throw new IllegalStateException("无法获取 ao_job id");
                return rs.getLong(1);
            }
        } catch (Exception e) {
            throw new IllegalStateException("创建自动下单 job 失败: " + e.getMessage(), e);
        }
    }

    public Job findJob(long id) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT * FROM ao_job WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                Job job = mapJob(rs);
                job.setItems(listItems(id));
                return job;
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询自动下单 job 失败: " + e.getMessage(), e);
        }
    }

    public Job findJobByOccurrence(String occurrenceKey) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT * FROM ao_job WHERE occurrence_key=?")) {
            ps.setString(1, occurrenceKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                Job job = mapJob(rs);
                job.setItems(listItems(job.getId()));
                return job;
            }
        } catch (Exception e) {
            throw new IllegalStateException("按 occurrence 查询 job 失败: " + e.getMessage(), e);
        }
    }

    public List<Job> listJobs(int limit, Long planId) {
        List<Job> out = new ArrayList<>();
        String sql = planId == null
                ? "SELECT * FROM ao_job ORDER BY id DESC LIMIT ?"
                : "SELECT * FROM ao_job WHERE plan_id=? ORDER BY id DESC LIMIT ?";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            int i = 1;
            if (planId != null) ps.setLong(i++, planId);
            ps.setInt(i, Math.max(1, Math.min(limit, 500)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(mapJob(rs));
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询自动下单 job 列表失败: " + e.getMessage(), e);
        }
        return out;
    }

    public List<Job> findWaitingJobs(LocalDateTime now) {
        List<Job> out = new ArrayList<>();
        String sql = "SELECT * FROM ao_job WHERE status='WAITING_SESSION' AND execute_at IS NOT NULL AND execute_at<=? ORDER BY id";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setObject(1, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(mapJob(rs));
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询等待执行的 job 失败: " + e.getMessage(), e);
        }
        return out;
    }

    public void updateJob(Job j) {
        String sql = "UPDATE ao_job SET status=?,started_at=?,finished_at=?,baseline_before=?,baseline_after=?,trigger_price=?,"
                + "grids_crossed=?,target_qty=?,submitted_qty=?,error_message=?,updated_at=NOW() WHERE id=?";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            int i = 1;
            ps.setString(i++, j.getStatus().name());
            ps.setObject(i++, j.getStartedAt());
            ps.setObject(i++, j.getFinishedAt());
            ps.setObject(i++, j.getBaselineBefore());
            ps.setObject(i++, j.getBaselineAfter());
            ps.setObject(i++, j.getTriggerPrice());
            ps.setObject(i++, j.getGridsCrossed());
            ps.setObject(i++, j.getTargetQty());
            ps.setInt(i++, j.getSubmittedQty() == null ? 0 : j.getSubmittedQty());
            ps.setString(i++, j.getErrorMessage());
            ps.setLong(i, j.getId());
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("更新自动下单 job 失败: " + e.getMessage(), e);
        }
    }

    /**
     * 多实例/重复 tick 的原子领取：只有仍处于 WAITING_SESSION 的 job 才能被一个调度器执行。
     */
    public boolean claimWaitingJob(long jobId) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("UPDATE ao_job SET status='PREPARING',updated_at=NOW() WHERE id=? AND status='WAITING_SESSION'")) {
            ps.setLong(1, jobId);
            return ps.executeUpdate() == 1;
        } catch (Exception e) {
            throw new IllegalStateException("领取自动下单 job 失败: " + e.getMessage(), e);
        }
    }

    /**
     * 启动恢复：把上次进程遗留的 PREPARING/SUBMITTING/RECONCILING job 标记为失败，
     * 返回关联计划供上层暂停，防止重启后重复下单。WAITING_SESSION 不在此处处理。
     */
    public List<Long> recoverInterruptedJobs() {
        List<Long> planIds = new ArrayList<>();
        String select = "SELECT DISTINCT plan_id FROM ao_job WHERE status IN ('PREPARING','SUBMITTING','RECONCILING')";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(select);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) planIds.add(rs.getLong(1));
        } catch (Exception e) {
            throw new IllegalStateException("查询中断 job 失败: " + e.getMessage(), e);
        }
        if (planIds.isEmpty()) return planIds;
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("UPDATE ao_job SET status='FAILED',error_message=?,finished_at=NOW(),updated_at=NOW() "
                     + "WHERE status IN ('PREPARING','SUBMITTING','RECONCILING')")) {
            ps.setString(1, "进程重启，job 中断；已保留记录并暂停计划，请人工核对当日委托");
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("恢复中断 job 失败: " + e.getMessage(), e);
        }
        return planIds;
    }

    public void addItem(JobItem x) {
        String sql = "INSERT INTO ao_job_item(job_id,plan_id,item_index,role,finance_type,asset_type,side,order_method,code,name,"
                + "contract_code,etf_code,etf_name,trade_type,price_type,price,qty,available_qty,order_id,status,filled_qty,"
                + "avg_fill_price,error_message,submitted_at,verified_at,raw_request,raw_response,created_at,updated_at) "
                + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            int i = 1;
            ps.setLong(i++, x.getJobId());
            ps.setLong(i++, x.getPlanId());
            ps.setInt(i++, x.getItemIndex() == null ? 0 : x.getItemIndex());
            ps.setString(i++, x.getRole());
            ps.setString(i++, (x.getFinanceType() == null ? FinanceType.NONE : x.getFinanceType()).name());
            ps.setString(i++, x.getAssetType().name());
            ps.setString(i++, x.getSide().name());
            ps.setString(i++, x.getOrderMethod().name());
            ps.setString(i++, x.getCode());
            ps.setString(i++, x.getName());
            ps.setString(i++, x.getContractCode());
            ps.setString(i++, x.getEtfCode());
            ps.setString(i++, x.getEtfName());
            ps.setString(i++, x.getTradeType());
            ps.setString(i++, x.getPriceType());
            ps.setObject(i++, x.getPrice());
            ps.setObject(i++, x.getQty());
            ps.setObject(i++, x.getAvailableQty());
            ps.setString(i++, x.getOrderId());
            ps.setString(i++, x.getStatus().name());
            ps.setInt(i++, x.getFilledQty() == null ? 0 : x.getFilledQty());
            ps.setObject(i++, x.getAvgFillPrice());
            ps.setString(i++, x.getErrorMessage());
            ps.setObject(i++, x.getSubmittedAt());
            ps.setObject(i++, x.getVerifiedAt());
            ps.setString(i++, x.getRawRequest());
            ps.setString(i++, x.getRawResponse());
            ps.setObject(i++, x.getCreatedAt());
            ps.setObject(i++, x.getUpdatedAt());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) x.setId(rs.getLong(1));
            }
        } catch (Exception e) {
            throw new IllegalStateException("写入自动下单 item 失败: " + e.getMessage(), e);
        }
    }

    public void updateItem(JobItem x) {
        String sql = "UPDATE ao_job_item SET order_id=?,status=?,filled_qty=?,avg_fill_price=?,error_message=?,submitted_at=?,"
                + "verified_at=?,raw_response=?,updated_at=NOW() WHERE id=?";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            int i = 1;
            ps.setString(i++, x.getOrderId());
            ps.setString(i++, x.getStatus().name());
            ps.setInt(i++, x.getFilledQty() == null ? 0 : x.getFilledQty());
            ps.setObject(i++, x.getAvgFillPrice());
            ps.setString(i++, x.getErrorMessage());
            ps.setObject(i++, x.getSubmittedAt());
            ps.setObject(i++, x.getVerifiedAt());
            ps.setString(i++, x.getRawResponse());
            ps.setLong(i, x.getId());
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("更新自动下单 item 失败: " + e.getMessage(), e);
        }
    }

    public List<JobItem> listItems(long jobId) {
        List<JobItem> out = new ArrayList<>();
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT * FROM ao_job_item WHERE job_id=? ORDER BY item_index,id")) {
            ps.setLong(1, jobId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(mapItem(rs));
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询自动下单 item 失败: " + e.getMessage(), e);
        }
        return out;
    }

    public List<JobItem> findGridItemsSince(long planId, LocalDateTime since) {
        List<JobItem> out = new ArrayList<>();
        String sql = "SELECT i.* FROM ao_job_item i WHERE i.plan_id=? AND i.order_method='GRID' AND i.created_at>=? AND i.status IN ('VERIFIED','SUBMITTED_UNVERIFIED') ORDER BY i.id";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setLong(1, planId);
            ps.setObject(2, since);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(mapItem(rs));
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询网格在途 item 失败: " + e.getMessage(), e);
        }
        return out;
    }

    // ------------------------------------------------------------------ events/grid/control/calendar

    public void addEvent(Long planId, Long jobId, String type, LocalDateTime time, String message, String detail) {
        String sql = "INSERT INTO ao_event(plan_id,job_id,event_type,event_time,message,detail) VALUES(?,?,?,?,?,?)";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            if (planId == null) ps.setNull(1, Types.BIGINT); else ps.setLong(1, planId);
            if (jobId == null) ps.setNull(2, Types.BIGINT); else ps.setLong(2, jobId);
            ps.setString(3, type);
            ps.setObject(4, time);
            ps.setString(5, message);
            ps.setString(6, detail);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("写入自动下单事件失败: " + e.getMessage(), e);
        }
    }

    public List<Event> listEvents(Long planId, Long jobId, int limit) {
        List<Event> out = new ArrayList<>();
        String sql;
        if (jobId != null) {
            sql = "SELECT * FROM ao_event WHERE job_id=? ORDER BY id DESC LIMIT ?";
        } else if (planId != null) {
            sql = "SELECT * FROM ao_event WHERE plan_id=? ORDER BY id DESC LIMIT ?";
        } else {
            sql = "SELECT * FROM ao_event ORDER BY id DESC LIMIT ?";
        }
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            int i = 1;
            if (jobId != null) ps.setLong(i++, jobId);
            else if (planId != null) ps.setLong(i++, planId);
            ps.setInt(i, Math.max(1, Math.min(limit, 1000)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(mapEvent(rs));
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询自动下单事件失败: " + e.getMessage(), e);
        }
        return out;
    }

    public GridState getGridState(long planId) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT * FROM ao_grid_state WHERE plan_id=?")) {
            ps.setLong(1, planId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                GridState s = new GridState();
                s.setPlanId(planId);
                s.setBaseline(rs.getBigDecimal("baseline"));
                s.setSleepPriceHigh(rs.getInt("sleep_price_high") != 0);
                s.setSleepPriceLow(rs.getInt("sleep_price_low") != 0);
                s.setSleepPositionMax(rs.getInt("sleep_position_max") != 0);
                s.setSleepPositionMin(rs.getInt("sleep_position_min") != 0);
                s.setPendingBuyQty(rs.getInt("pending_buy_qty"));
                s.setPendingSellQty(rs.getInt("pending_sell_qty"));
                s.setLastPrice(rs.getBigDecimal("last_price"));
                s.setLastQuoteAt(rs.getObject("last_quote_at", LocalDateTime.class));
                s.setLastTriggerAt(rs.getObject("last_trigger_at", LocalDateTime.class));
                s.setVersion(rs.getLong("version"));
                return s;
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询网格状态失败: " + e.getMessage(), e);
        }
    }

    public void saveGridState(GridState s) {
        String sql = "INSERT INTO ao_grid_state(plan_id,baseline,sleep_price_high,sleep_price_low,sleep_position_max,sleep_position_min,"
                + "pending_buy_qty,pending_sell_qty,last_price,last_quote_at,last_trigger_at,version,updated_at) "
                + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,NOW()) ON DUPLICATE KEY UPDATE baseline=VALUES(baseline),"
                + "sleep_price_high=VALUES(sleep_price_high),sleep_price_low=VALUES(sleep_price_low),"
                + "sleep_position_max=VALUES(sleep_position_max),sleep_position_min=VALUES(sleep_position_min),"
                + "pending_buy_qty=VALUES(pending_buy_qty),pending_sell_qty=VALUES(pending_sell_qty),last_price=VALUES(last_price),"
                + "last_quote_at=VALUES(last_quote_at),last_trigger_at=VALUES(last_trigger_at),version=version+1,updated_at=NOW()";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            int i = 1;
            ps.setLong(i++, s.getPlanId());
            ps.setBigDecimal(i++, s.getBaseline());
            ps.setInt(i++, s.isSleepPriceHigh() ? 1 : 0);
            ps.setInt(i++, s.isSleepPriceLow() ? 1 : 0);
            ps.setInt(i++, s.isSleepPositionMax() ? 1 : 0);
            ps.setInt(i++, s.isSleepPositionMin() ? 1 : 0);
            ps.setInt(i++, s.getPendingBuyQty() == null ? 0 : s.getPendingBuyQty());
            ps.setInt(i++, s.getPendingSellQty() == null ? 0 : s.getPendingSellQty());
            ps.setBigDecimal(i++, s.getLastPrice());
            ps.setObject(i++, s.getLastQuoteAt());
            ps.setObject(i++, s.getLastTriggerAt());
            ps.setLong(i, s.getVersion() == null ? 0 : s.getVersion());
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("保存网格状态失败: " + e.getMessage(), e);
        }
    }

    public Control getControl() {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT * FROM ao_control WHERE id=1");
             ResultSet rs = ps.executeQuery()) {
            Control c = new Control();
            if (rs.next()) {
                c.setKillSwitch(rs.getInt("kill_switch") != 0);
                c.setUpdatedAt(rs.getObject("updated_at", LocalDateTime.class));
            } else {
                c.setKillSwitch(true);
            }
            return c;
        } catch (Exception e) {
            throw new IllegalStateException("查询自动下单总开关失败: " + e.getMessage(), e);
        }
    }

    public void setKillSwitch(boolean kill) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("UPDATE ao_control SET kill_switch=?,updated_at=NOW() WHERE id=1")) {
            ps.setInt(1, kill ? 1 : 0);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("更新自动下单总开关失败: " + e.getMessage(), e);
        }
    }

    public Boolean getTradingDayOverride(LocalDate date) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT trading FROM ao_trade_calendar WHERE trade_date=?")) {
            ps.setObject(1, date);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) != 0 : null;
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询交易日历失败: " + e.getMessage(), e);
        }
    }

    public void setTradingDay(LocalDate date, boolean trading, String note) {
        String sql = "INSERT INTO ao_trade_calendar(trade_date,trading,note,updated_at) VALUES(?,?,?,NOW()) "
                + "ON DUPLICATE KEY UPDATE trading=VALUES(trading),note=VALUES(note),updated_at=NOW()";
        try (Connection cn = dataSource.getConnection(); PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setObject(1, date);
            ps.setInt(2, trading ? 1 : 0);
            ps.setString(3, note);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("更新交易日历失败: " + e.getMessage(), e);
        }
    }

    public boolean tryLockGrid(long planId, String owner, LocalDateTime now, LocalDateTime until) {
        try (Connection cn = dataSource.getConnection()) {
            try (PreparedStatement ps = cn.prepareStatement("DELETE FROM ao_grid_lock WHERE plan_id=? AND locked_until < ?")) {
                ps.setLong(1, planId); ps.setObject(2, now); ps.executeUpdate();
            }
            try (PreparedStatement ps = cn.prepareStatement("INSERT IGNORE INTO ao_grid_lock(plan_id,owner,locked_until) VALUES(?,?,?)")) {
                ps.setLong(1, planId); ps.setString(2, owner); ps.setObject(3, until);
                return ps.executeUpdate() == 1;
            }
        } catch (Exception e) {
            throw new IllegalStateException("获取网格锁失败: " + e.getMessage(), e);
        }
    }

    public void releaseGridLock(long planId, String owner) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("DELETE FROM ao_grid_lock WHERE plan_id=? AND owner=?")) {
            ps.setLong(1, planId); ps.setString(2, owner); ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("释放网格锁失败: " + e.getMessage(), e);
        }
    }

    public int countItemsToday(long planId, LocalDate day) {
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement("SELECT COUNT(*) FROM ao_job_item WHERE plan_id=? AND created_at>=? AND created_at<?")) {
            LocalDateTime start = day.atStartOfDay();
            ps.setLong(1, planId);
            ps.setObject(2, start);
            ps.setObject(3, start.plusDays(1));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (Exception e) {
            throw new IllegalStateException("统计计划当日订单数失败: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ mapping

    private Plan mapPlan(ResultSet rs) throws Exception {
        Plan p = new Plan();
        p.setId(rs.getLong("id"));
        p.setName(rs.getString("name"));
        p.setAssetType(AssetType.valueOf(rs.getString("asset_type")));
        p.setSide(Side.valueOf(rs.getString("side")));
        p.setOrderMethod(OrderMethod.valueOf(rs.getString("order_method")));
        p.setMode(Mode.valueOf(rs.getString("mode")));
        p.setAccountType(rs.getString("account_type"));
        String bm = rs.getString("buy_mode");
        p.setBuyMode(bm == null ? null : BuyMode.valueOf(bm));
        p.setEnabled(rs.getInt("enabled") != 0);
        p.setStatus(PlanStatus.valueOf(rs.getString("status")));
        p.setScheduleType(ScheduleType.valueOf(rs.getString("schedule_type")));
        p.setScheduleExpr(rs.getString("schedule_expr"));
        p.setTimezone(rs.getString("timezone"));
        p.setTriggerTime(rs.getString("trigger_time"));
        p.setExecutionPolicy(ExecutionPolicy.valueOf(rs.getString("execution_policy")));
        p.setExecutionTime(rs.getString("execution_time"));
        p.setEffectiveFrom(rs.getObject("effective_from", LocalDate.class));
        p.setEffectiveTo(rs.getObject("effective_to", LocalDate.class));
        String cfg = rs.getString("config_json");
        p.setConfig(cfg == null || cfg.isBlank() ? new PlanConfig() : JSON.parseObject(cfg, PlanConfig.class));
        p.setNextRunAt(rs.getObject("next_run_at", LocalDateTime.class));
        p.setLastRunAt(rs.getObject("last_run_at", LocalDateTime.class));
        p.setConsecutiveFailures(rs.getInt("consecutive_failures"));
        p.setErrorMessage(rs.getString("error_message"));
        p.setCreatedAt(rs.getObject("created_at", LocalDateTime.class));
        p.setUpdatedAt(rs.getObject("updated_at", LocalDateTime.class));
        return p;
    }

    private Job mapJob(ResultSet rs) throws Exception {
        Job j = new Job();
        j.setId(rs.getLong("id"));
        j.setPlanId(rs.getLong("plan_id"));
        j.setPlanName(rs.getString("plan_name"));
        j.setOccurrenceKey(rs.getString("occurrence_key"));
        j.setAssetType(AssetType.valueOf(rs.getString("asset_type")));
        j.setSide(Side.valueOf(rs.getString("side")));
        j.setOrderMethod(OrderMethod.valueOf(rs.getString("order_method")));
        j.setMode(Mode.valueOf(rs.getString("mode")));
        j.setStatus(JobStatus.valueOf(rs.getString("status")));
        j.setTriggerType(TriggerType.valueOf(rs.getString("trigger_type")));
        j.setScheduledAt(rs.getObject("scheduled_at", LocalDateTime.class));
        j.setExecuteAt(rs.getObject("execute_at", LocalDateTime.class));
        j.setStartedAt(rs.getObject("started_at", LocalDateTime.class));
        j.setFinishedAt(rs.getObject("finished_at", LocalDateTime.class));
        j.setBaselineBefore(rs.getBigDecimal("baseline_before"));
        j.setBaselineAfter(rs.getBigDecimal("baseline_after"));
        j.setTriggerPrice(rs.getBigDecimal("trigger_price"));
        j.setGridsCrossed(rs.getObject("grids_crossed", Integer.class));
        j.setTargetQty(rs.getObject("target_qty", Integer.class));
        j.setSubmittedQty(rs.getInt("submitted_qty"));
        j.setErrorMessage(rs.getString("error_message"));
        j.setCreatedAt(rs.getObject("created_at", LocalDateTime.class));
        j.setUpdatedAt(rs.getObject("updated_at", LocalDateTime.class));
        return j;
    }

    private JobItem mapItem(ResultSet rs) throws Exception {
        JobItem x = new JobItem();
        x.setId(rs.getLong("id"));
        x.setJobId(rs.getLong("job_id"));
        x.setPlanId(rs.getLong("plan_id"));
        x.setItemIndex(rs.getInt("item_index"));
        x.setRole(rs.getString("role"));
        x.setFinanceType(FinanceType.valueOf(rs.getString("finance_type")));
        x.setAssetType(AssetType.valueOf(rs.getString("asset_type")));
        x.setSide(Side.valueOf(rs.getString("side")));
        x.setOrderMethod(OrderMethod.valueOf(rs.getString("order_method")));
        x.setCode(rs.getString("code"));
        x.setName(rs.getString("name"));
        x.setContractCode(rs.getString("contract_code"));
        x.setEtfCode(rs.getString("etf_code"));
        x.setEtfName(rs.getString("etf_name"));
        x.setTradeType(rs.getString("trade_type"));
        x.setPriceType(rs.getString("price_type"));
        x.setPrice(rs.getBigDecimal("price"));
        x.setQty(rs.getObject("qty", Integer.class));
        x.setAvailableQty(rs.getBigDecimal("available_qty"));
        x.setOrderId(rs.getString("order_id"));
        x.setStatus(ItemStatus.valueOf(rs.getString("status")));
        x.setFilledQty(rs.getInt("filled_qty"));
        x.setAvgFillPrice(rs.getBigDecimal("avg_fill_price"));
        x.setErrorMessage(rs.getString("error_message"));
        x.setSubmittedAt(rs.getObject("submitted_at", LocalDateTime.class));
        x.setVerifiedAt(rs.getObject("verified_at", LocalDateTime.class));
        x.setRawRequest(rs.getString("raw_request"));
        x.setRawResponse(rs.getString("raw_response"));
        x.setCreatedAt(rs.getObject("created_at", LocalDateTime.class));
        x.setUpdatedAt(rs.getObject("updated_at", LocalDateTime.class));
        return x;
    }

    private Event mapEvent(ResultSet rs) throws Exception {
        Event e = new Event();
        e.setId(rs.getLong("id"));
        e.setPlanId(rs.getObject("plan_id", Long.class));
        e.setJobId(rs.getObject("job_id", Long.class));
        e.setEventType(rs.getString("event_type"));
        e.setEventTime(rs.getObject("event_time", LocalDateTime.class));
        e.setMessage(rs.getString("message"));
        e.setDetail(rs.getString("detail"));
        return e;
    }
}
