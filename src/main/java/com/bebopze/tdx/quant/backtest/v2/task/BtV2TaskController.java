package com.bebopze.tdx.quant.backtest.v2.task;

import com.bebopze.tdx.quant.backtest.v2.job.BtV2CreateTaskRequest;
import com.bebopze.tdx.quant.backtest.v2.job.BtV2JobDTO;
import com.bebopze.tdx.quant.backtest.v2.job.BtV2JobLogDTO;
import com.bebopze.tdx.quant.backtest.v2.job.BtV2JobService;
import com.bebopze.tdx.quant.backtest.v2.job.BtV2TaskQueryService;
import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPageDTO;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;


/**
 * 个股回测 V2 - 任务创建、执行、结果查询。
 */
@RestController
@RequestMapping("/api/backtest/v2")
@Tag(name = "回测V2-任务", description = "任务创建 / Job / 全字段结果 / 个股K线")
public class BtV2TaskController {

    private final BtV2JobService jobService;
    private final BtV2TaskQueryService queryService;

    public BtV2TaskController(BtV2JobService jobService, BtV2TaskQueryService queryService) {
        this.jobService = jobService;
        this.queryService = queryService;
    }

    @Operation(summary = "创建 V2 回测任务（异步）")
    @PostMapping("/task/create")
    public Result<BtV2JobDTO> create(@RequestBody BtV2CreateTaskRequest req) {
        return Result.SUC(jobService.create(req));
    }

    @Operation(summary = "V2 回测任务全字段分页")
    @GetMapping("/task/page")
    public Result<OptionBsPageDTO<BtTaskDO>> page(@RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "50") int size,
                                                  @RequestParam(required = false) Long taskId,
                                                  @RequestParam(required = false) Integer batchNo,
                                                  @RequestParam(required = false) String keyword,
                                                  @RequestParam(required = false) Integer status,
                                                  @RequestParam(required = false) Integer favoriteFlag,
                                                  @RequestParam(required = false) Integer failFastFlag,
                                                  @RequestParam(required = false) LocalDate startDate,
                                                  @RequestParam(required = false) LocalDate endDate,
                                                  @RequestParam(defaultValue = "totalReturn") String sortBy,
                                                  @RequestParam(defaultValue = "desc") String sortDir) {
        return Result.SUC(queryService.page(page, size, taskId, batchNo, keyword, status, favoriteFlag,
                                            failFastFlag, startDate, endDate, sortBy, sortDir));
    }

    @Operation(summary = "V2 个股 K 线 + B/S 标记")
    @GetMapping("/task/{id}/stock-kline")
    public Result<BtV2StockKlineDTO> stockKline(@PathVariable long id, @RequestParam String stockCode) {
        return Result.SUC(queryService.stockKline(id, stockCode));
    }

    @Operation(summary = "按批次查询 Job")
    @GetMapping("/job/by-batch/{batchNo}")
    public Result<BtV2JobDTO> byBatch(@PathVariable int batchNo) {
        return Result.SUC(jobService.byBatchNo(batchNo));
    }

    @Operation(summary = "Job 历史分页")
    @GetMapping("/job/page")
    public Result<OptionBsPageDTO<BtV2JobDTO>> jobPage(@RequestParam(defaultValue = "1") int page,
                                                       @RequestParam(defaultValue = "20") int size,
                                                       @RequestParam(required = false) String status,
                                                       @RequestParam(required = false) String keyword) {
        return Result.SUC(jobService.page(page, size, status, keyword));
    }

    @Operation(summary = "当前执行 Job", description = "优先返回 RUNNING/QUEUED，否则返回最近 Job")
    @GetMapping("/job/current")
    public Result<BtV2JobDTO> current() {
        return Result.SUC(jobService.current());
    }

    @Operation(summary = "查询执行 Job")
    @GetMapping("/job/{id}")
    public Result<BtV2JobDTO> job(@PathVariable long id) {
        return Result.SUC(jobService.get(id));
    }

    @Operation(summary = "执行日志")
    @GetMapping("/job/{id}/logs")
    public Result<List<BtV2JobLogDTO>> logs(@PathVariable long id,
                                            @RequestParam(defaultValue = "200") int limit) {
        return Result.SUC(jobService.logs(id, limit));
    }

    @Operation(summary = "取消执行 Job")
    @PostMapping("/job/{id}/cancel")
    public Result<BtV2JobDTO> cancel(@PathVariable long id) {
        return Result.SUC(jobService.cancel(id));
    }


}