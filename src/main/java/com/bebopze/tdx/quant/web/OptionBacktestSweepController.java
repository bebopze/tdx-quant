package com.bebopze.tdx.quant.web;

import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsSweepStateDTO;
import com.bebopze.tdx.quant.service.impl.OptionBtSweepService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * 期权BS回测 sweep（仅摘要）接口。
 * 不创建普通 obt_task，不保存每个候选的逐笔/逐日明细。
 */
@RestController
@RequestMapping("/api/option/backtest/sweep")
@Tag(name = "期权BS回测-Sweep", description = "5,313,072标准网格 · 只存摘要 · 无完整明细写库")
public class OptionBacktestSweepController {

    @Autowired
    private OptionBtSweepService sweepService;

    @Operation(summary = "启动 full 标准网格 sweep（5,313,072组，多线程，仅摘要）")
    @PostMapping("/start")
    public Result<OptionBsSweepStateDTO> start(@RequestParam(defaultValue = "8") int threads) {
        return Result.SUC(sweepService.startFull(threads));
    }

    @Operation(summary = "sweep状态")
    @GetMapping("/{id}")
    public Result<OptionBsSweepStateDTO> state(@PathVariable long id) {
        return Result.SUC(sweepService.state(id));
    }

    @Operation(summary = "取消sweep（在当前1024候选分片完成后停止；可resume）")
    @PostMapping("/{id}/cancel")
    public Result<OptionBsSweepStateDTO> cancel(@PathVariable long id) {
        return Result.SUC(sweepService.cancel(id));
    }

    @Operation(summary = "恢复 interrupted/cancelled sweep")
    @PostMapping("/{id}/resume")
    public Result<OptionBsSweepStateDTO> resume(@PathVariable long id) {
        return Result.SUC(sweepService.resume(id));
    }
}
