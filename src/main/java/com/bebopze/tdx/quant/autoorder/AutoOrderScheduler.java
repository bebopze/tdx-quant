package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.Job;
import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.Plan;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 每个 tick：网格监控 -> 到期计划 -> 等待交易时段的 job。
 * 多实例可通过 claim/next_run_at 与 occurrence_key 保证同一发生不重复；生产若多实例，
 * 建议单实例调度或数据库 lease。
 */
@Slf4j
@Component
public class AutoOrderScheduler {

    private static final DateTimeFormatter KEY_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final AutoOrderRepository repo;
    private final AutoOrderPlanService planService;
    private final AutoOrderScheduleService scheduleService;
    private final AutoOrderExecutionService executionService;
    private final AutoOrderGridService gridService;
    private final AutoOrderTradingCalendar calendar;
    private final boolean schedulerEnabled;
    private final boolean liveEnabled;
    private final long missedGraceSeconds;

    public AutoOrderScheduler(AutoOrderRepository repo,
                              AutoOrderPlanService planService,
                              AutoOrderScheduleService scheduleService,
                              AutoOrderExecutionService executionService,
                              AutoOrderGridService gridService,
                              AutoOrderTradingCalendar calendar,
                              @Value("${auto-order.scheduler-enabled:true}") boolean schedulerEnabled,
                              @Value("${auto-order.live-enabled:false}") boolean liveEnabled,
                              @Value("${auto-order.missed-grace-seconds:300}") long missedGraceSeconds) {
        this.repo = repo;
        this.planService = planService;
        this.scheduleService = scheduleService;
        this.executionService = executionService;
        this.gridService = gridService;
        this.calendar = calendar;
        this.schedulerEnabled = schedulerEnabled;
        this.liveEnabled = liveEnabled;
        this.missedGraceSeconds = Math.max(0, missedGraceSeconds);
    }

    @Scheduled(fixedDelayString = "${auto-order.poll-ms:2000}", initialDelayString = "${auto-order.initial-delay-ms:15000}")
    public void scheduledTick() {
        if (!schedulerEnabled) return;
        tick(LocalDateTime.now());
    }

    public void tick(LocalDateTime now) {
        try {
            gridService.process(now);
        } catch (Exception e) {
            log.error("自动下单网格 tick 失败: {}", e.getMessage(), e);
        }
        try {
            processDuePlans(now);
        } catch (Exception e) {
            log.error("自动下单到期计划 tick 失败: {}", e.getMessage(), e);
        }
        try {
            processWaitingJobs(now);
        } catch (Exception e) {
            log.error("自动下单等待 job tick 失败: {}", e.getMessage(), e);
        }
    }

    public void processDuePlans(LocalDateTime now) {
        if (repo.getControl().isKillSwitch()) return;
        List<Plan> due = repo.findDuePlans(now, 100);
        for (Plan plan : due) {
            try {
                processDuePlan(plan, now);
            } catch (Exception e) {
                log.error("计划 {} 创建 job 失败: {}", plan.getId(), e.getMessage(), e);
                repo.addEvent(plan.getId(), null, "SCHEDULE_ERROR", now, "调度失败", e.getMessage());
            }
        }
    }

    private void processDuePlan(Plan plan, LocalDateTime now) {
        LocalDateTime expected = plan.getNextRunAt();
        LocalDateTime next = scheduleService.nextRun(plan, now, calendar);
        if (!repo.claimPlanNextRun(plan.getId(), expected, next)) return;
        if (next == null) {
            repo.addEvent(plan.getId(), null, "NO_FUTURE_RUN", now, "没有未来触发时间", null);
            return;
        }
        LocalDateTime executeAt;
        try {
            executeAt = scheduleService.executionAt(plan, expected == null ? now : expected);
        } catch (Exception e) {
            repo.addEvent(plan.getId(), null, "SCHEDULE_CONFIG_ERROR", now, "执行时间配置错误", e.getMessage());
            return;
        }
        String occurrence = "PLAN-" + plan.getId() + "-" + (expected == null ? now : expected).format(KEY_TIME);
        if (repo.findJobByOccurrence(occurrence) != null) return;

        Job job = new Job();
        job.setPlanId(plan.getId());
        job.setPlanName(plan.getName());
        job.setOccurrenceKey(occurrence);
        job.setAssetType(plan.getAssetType());
        job.setSide(plan.getSide());
        job.setOrderMethod(plan.getOrderMethod());
        job.setMode(plan.getMode());
        job.setStatus(JobStatus.WAITING_SESSION);
        job.setTriggerType(TriggerType.SCHEDULED);
        job.setScheduledAt(expected);
        job.setExecuteAt(executeAt);
        job.setSubmittedQty(0);
        job.setCreatedAt(now);
        job.setUpdatedAt(now);
        long jobId = repo.createJob(job);
        job.setId(jobId);
        repo.addEvent(plan.getId(), jobId, "SCHEDULED", now,
                "计划触发，等待执行时段", "scheduledAt=" + expected + ", executeAt=" + executeAt);

        if (plan.getMode() == Mode.LIVE && !liveEnabled) {
            skip(job, plan, now, "LIVE 自动下单未开启");
            return;
        }
        if (now.isAfter(executeAt.plusSeconds(missedGraceSeconds))) {
            miss(job, plan, now, "错过执行时间，按 misfire 策略不补单");
        }
    }

    public void processWaitingJobs(LocalDateTime now) {
        List<Job> jobs = repo.findWaitingJobs(now);
        for (Job job : jobs) {
            try {
                processWaitingJob(job, now);
            } catch (Exception e) {
                log.error("job {} 执行失败: {}", job.getId(), e.getMessage(), e);
                Plan plan = repo.findPlan(job.getPlanId());
                if (plan != null) {
                    executionService.finishFailed(job, plan, now, "执行异常: " + e.getMessage(), true);
                }
            }
        }
    }

    private void processWaitingJob(Job job, LocalDateTime now) {
        Plan plan = repo.findPlan(job.getPlanId());
        if (plan == null) {
            job.setStatus(JobStatus.FAILED);
            job.setErrorMessage("计划不存在");
            job.setFinishedAt(now);
            repo.updateJob(job);
            return;
        }
        if (repo.getControl().isKillSwitch()) {
            skip(job, plan, now, "全局 Kill Switch 开启，禁止下单");
            return;
        }
        if (plan.getStatus() != PlanStatus.ENABLED || !plan.isEnabled()) {
            skip(job, plan, now, "计划未处于启用状态");
            return;
        }
        if (plan.getMode() == Mode.LIVE && !liveEnabled) {
            skip(job, plan, now, "LIVE 自动下单未开启");
            return;
        }
        if (job.getExecuteAt() != null && now.isAfter(job.getExecuteAt().plusSeconds(missedGraceSeconds))) {
            miss(job, plan, now, "错过执行时间，按 misfire 策略不补单");
            return;
        }
        if (!orderWindow(plan, now)) return;
        if (!repo.claimWaitingJob(job.getId())) return;
        job.setStatus(JobStatus.PREPARING);
        executionService.executeJob(job, plan, now, null);
    }

    private boolean orderWindow(Plan plan, LocalDateTime now) {
        if (plan.getExecutionPolicy() == ExecutionPolicy.CALL_AUCTION_SUBMIT) {
            return AutoOrderMarketSession.isCallAuction(now);
        }
        return AutoOrderMarketSession.isContinuousAuction(now);
    }

    private void skip(Job job, Plan plan, LocalDateTime now, String reason) {
        job.setStatus(JobStatus.SKIPPED);
        job.setErrorMessage(reason);
        job.setFinishedAt(now);
        repo.updateJob(job);
        repo.addEvent(plan.getId(), job.getId(), "SKIPPED", now, reason, null);
    }

    private void miss(Job job, Plan plan, LocalDateTime now, String reason) {
        job.setStatus(JobStatus.MISSED);
        job.setErrorMessage(reason);
        job.setFinishedAt(now);
        repo.updateJob(job);
        repo.addEvent(plan.getId(), job.getId(), "MISSED", now, reason, "scheduled=" + job.getScheduledAt() + ", executeAt=" + job.getExecuteAt());
    }
}
