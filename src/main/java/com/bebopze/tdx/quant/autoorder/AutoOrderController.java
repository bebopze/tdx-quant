package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.*;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.AssetType;
import com.bebopze.tdx.quant.common.domain.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 自动下单 API。所有改变交易/计划状态的接口均为 POST/PUT；LIVE 受全局开关保护。
 */
@RestController
@RequestMapping("/api/auto-order")
@Tag(name = "自动下单", description = "股票/ETF 与 ETF 期权自动下单计划、网格、执行和审计")
public class AutoOrderController {

    private final AutoOrderPlanService planService;
    private final AutoOrderExecutionService executionService;
    private final AutoOrderGridService gridService;
    private final AutoOrderRepository repo;

    public AutoOrderController(AutoOrderPlanService planService,
                               AutoOrderExecutionService executionService,
                               AutoOrderGridService gridService,
                               AutoOrderRepository repo) {
        this.planService = planService;
        this.executionService = executionService;
        this.gridService = gridService;
        this.repo = repo;
    }

    @Operation(summary = "计划列表")
    @GetMapping("/plans")
    public Result<List<Plan>> plans() {
        return Result.SUC(planService.listPlans());
    }

    @Operation(summary = "创建计划")
    @PostMapping("/plans")
    public Result<Plan> create(@RequestBody Plan request) {
        return Result.SUC(planService.createPlan(request));
    }

    @Operation(summary = "计划详情")
    @GetMapping("/plans/{id}")
    public Result<Plan> plan(@PathVariable long id) {
        return Result.SUC(planService.getPlan(id));
    }

    @Operation(summary = "更新计划")
    @PutMapping("/plans/{id}")
    public Result<Plan> update(@PathVariable long id, @RequestBody Plan request) {
        return Result.SUC(planService.updatePlan(id, request));
    }

    @Operation(summary = "启用计划")
    @PostMapping("/plans/{id}/enable")
    public Result<Plan> enable(@PathVariable long id) {
        return Result.SUC(planService.enable(id));
    }

    @Operation(summary = "暂停计划")
    @PostMapping("/plans/{id}/pause")
    public Result<Plan> pause(@PathVariable long id) {
        return Result.SUC(planService.pause(id));
    }

    @Operation(summary = "恢复计划")
    @PostMapping("/plans/{id}/resume")
    public Result<Plan> resume(@PathVariable long id) {
        return Result.SUC(planService.resume(id));
    }

    @Operation(summary = "禁用计划")
    @PostMapping("/plans/{id}/disable")
    public Result<Plan> disable(@PathVariable long id) {
        return Result.SUC(planService.disable(id));
    }

    @Operation(summary = "删除未运行且无历史任务的计划")
    @DeleteMapping("/plans/{id}")
    public Result<Void> delete(@PathVariable long id) {
        planService.delete(id);
        return Result.SUC();
    }

    @Operation(summary = "未来运行时间")
    @GetMapping("/plans/{id}/next-runs")
    public Result<List<LocalDateTime>> nextRuns(@PathVariable long id, @RequestParam(defaultValue = "5") int count) {
        return Result.SUC(planService.nextRuns(id, count));
    }

    @Operation(summary = "预演（不提交）")
    @PostMapping("/plans/{id}/preview")
    public Result<Preview> preview(@PathVariable long id) {
        Plan p = planService.getPlan(id);
        if (p.getOrderMethod() == AutoOrderEnums.OrderMethod.GRID) {
            return Result.SUC(gridService.preview(p, LocalDateTime.now()));
        }
        return Result.SUC(executionService.previewScheduled(p, LocalDateTime.now()));
    }

    @Operation(summary = "手动 DRY_RUN 执行（不真实下单）")
    @PostMapping("/plans/{id}/run-now")
    public Result<Job> runNow(@PathVariable long id) {
        Plan p = planService.getPlan(id);
        return Result.SUC(executionService.runNow(p, LocalDateTime.now()));
    }

    @Operation(summary = "任务列表")
    @GetMapping("/jobs")
    public Result<List<Job>> jobs(@RequestParam(required = false) Long planId,
                                  @RequestParam(defaultValue = "100") int limit) {
        return Result.SUC(repo.listJobs(limit, planId));
    }

    @Operation(summary = "任务详情")
    @GetMapping("/jobs/{id}")
    public Result<Job> job(@PathVariable long id) {
        Job job = repo.findJob(id);
        if (job == null) throw new AutoOrderBusinessException("任务不存在: " + id);
        return Result.SUC(job);
    }

    @Operation(summary = "任务事件")
    @GetMapping("/jobs/{id}/events")
    public Result<List<Event>> jobEvents(@PathVariable long id) {
        return Result.SUC(repo.listEvents(null, id, 500));
    }

    @Operation(summary = "计划事件")
    @GetMapping("/plans/{id}/events")
    public Result<List<Event>> planEvents(@PathVariable long id) {
        return Result.SUC(repo.listEvents(id, null, 500));
    }

    @Operation(summary = "全局控制状态")
    @GetMapping("/control")
    public Result<Control> control() {
        return Result.SUC(planService.control());
    }

    @Operation(summary = "全局 Kill Switch")
    @PostMapping("/control/kill-switch")
    public Result<Control> killSwitch(@RequestBody KillSwitchRequest request) {
        return Result.SUC(planService.setKillSwitch(request.isKillSwitch()));
    }

    @Operation(summary = "实时持仓（只读，供预演/排查）")
    @GetMapping("/positions")
    public Result<List<Position>> positions(@RequestParam AssetType assetType) {
        return Result.SUC(executionService.positions(assetType));
    }

    @Operation(summary = "实时行情（只读，供预演/排查）")
    @GetMapping("/quote")
    public Result<Quote> quote(@RequestParam AssetType assetType, @RequestParam String code) {
        return Result.SUC(executionService.quote(assetType, code));
    }

    @Operation(summary = "维护交易日历")
    @PostMapping("/calendar")
    public Result<Void> calendar(@RequestBody CalendarRequest request) {
        if (request.getDate() == null) throw new AutoOrderBusinessException("日期不能为空");
        planService.setTradingDay(request.getDate(), request.isTrading(), request.getNote());
        return Result.SUC();
    }

    @ExceptionHandler(AutoOrderBusinessException.class)
    public Result<Void> businessError(AutoOrderBusinessException e) {
        return Result.ERR(e.getMessage());
    }
}
