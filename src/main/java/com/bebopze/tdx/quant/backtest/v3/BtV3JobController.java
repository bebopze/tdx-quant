package com.bebopze.tdx.quant.backtest.v3;

import com.bebopze.tdx.quant.common.domain.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 回测 V3：14,695,199 组合分块执行、暂停/恢复。
 */
@RestController
@RequestMapping("/api/backtest/v3/job")
@Tag(name = "回测V3-任务", description = "V3 全量组合任务、分块、暂停/恢复")
public class BtV3JobController {

    private final BtV3JobService service;

    public BtV3JobController(BtV3JobService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "创建 V3 全量组合任务（默认 N=1，9组58条件）")
    public Result<BtV3JobDTO> create(@RequestBody BtV3CreateRequest req) {
        return Result.SUC(service.create(req));
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询 V3 job")
    public Result<BtV3JobDTO> get(@PathVariable long id) {
        return Result.SUC(service.get(id));
    }

    @GetMapping
    @Operation(summary = "最近 V3 jobs")
    public Result<List<BtV3JobDTO>> list(@RequestParam(defaultValue = "20") int limit) {
        return Result.SUC(service.list(limit));
    }

    @GetMapping("/{id}/incidents")
    @Operation(summary = "任务中断/暂停/失败事件")
    public Result<List<BtV3JobIncidentDTO>> incidents(@PathVariable long id) {
        return Result.SUC(service.incidents(id));
    }

    @GetMapping("/{id}/results")
    @Operation(summary = "全量组合指标分页")
    public Result<BtV3ResultPageDTO> results(@PathVariable long id,
                                             @RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "50") int size,
                                             @RequestParam(defaultValue = "totalReturn") String sort,
                                             @RequestParam(defaultValue = "false") boolean asc,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) Double minReturn,
                                             @RequestParam(required = false) Double maxReturn,
                                             @RequestParam(required = false) Integer batchNo,
                                             @RequestParam(required = false) Integer status,
                                             @RequestParam(required = false) Integer failFastFlag) {
        return Result.SUC(service.results(id, page, size, sort, asc, keyword, minReturn, maxReturn,
                                          batchNo, status, failFastFlag));
    }

    @GetMapping("/{id}/chunks")
    @Operation(summary = "chunk 进度")
    public Result<List<BtV3ChunkDTO>> chunks(@PathVariable long id) {
        return Result.SUC(service.chunks(id));
    }

    @GetMapping("/{id}/top-tasks")
    @Operation(summary = "TOP N 明细任务")
    public Result<List<BtV3TopTaskDTO>> topTasks(@PathVariable long id) {
        return Result.SUC(service.topTasks(id));
    }

    @PostMapping("/{id}/pause")
    @Operation(summary = "暂停：当前 chunk 跑完后进入 PAUSED")
    public Result<BtV3JobDTO> pause(@PathVariable long id) {
        return Result.SUC(service.pause(id));
    }

    @PostMapping("/{id}/resume")
    @Operation(summary = "恢复 PAUSED/FAILED 任务")
    public Result<BtV3JobDTO> resume(@PathVariable long id) {
        return Result.SUC(service.resume(id));
    }
}
