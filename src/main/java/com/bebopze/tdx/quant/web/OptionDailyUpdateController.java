package com.bebopze.tdx.quant.web;

import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionDailyUpdateReportDTO;
import com.bebopze.tdx.quant.service.OptionDailyUpdateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;


/**
 * 期权数据日更 - 运维接口
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@RestController
@RequestMapping("/api/option/daily-update")
@Tag(name = "期权数据日更", description = "期权日线行情 增量更新（行情来源：客户 C237 行情 API）")
public class OptionDailyUpdateController {


    @Autowired
    private OptionDailyUpdateService optionDailyUpdateService;


    /**
     * 手动触发（异步；同一时间只允许一个任务）
     *
     * @param force  跳过「今日是否已完整」检查（补跑默认会检查）
     * @param dryRun 试跑：只取数/合并，不写库
     */
    @Operation(summary = "手动触发期权数据日更（异步）",
            description = "取 universe -> 逐合约取 20 日窗口日线 -> 合并 kline_his -> 补录新合约；" +
                    "同一时间只允许一个日更任务；用 /status 查看进度与最近一次报告")
    @GetMapping(value = "/run")
    public Result<String> run(@Schema(description = "跳过完整性检查", example = "false")
                              @RequestParam(required = false, defaultValue = "false") boolean force,

                              @Schema(description = "试跑（不写库）", example = "false")
                              @RequestParam(required = false, defaultValue = "false") boolean dryRun) {

        boolean started = optionDailyUpdateService.startManualAsync(force, dryRun);
        return Result.SUC(started ? "STARTED" : "BUSY",
                          started ? "已启动（GET /api/option/daily-update/status 查看进度）" : "已有期权日更任务在执行");
    }


    /**
     * 运行状态 + 最近一次报告
     */
    @Operation(summary = "期权数据日更 - 运行状态", description = "running / 配置摘要 / 最近一次运行报告（含额度、各交易所最新行情日、失败明细）")
    @GetMapping(value = "/status")
    public Result<Map<String, Object>> status() {
        return Result.SUC(optionDailyUpdateService.status());
    }


    /**
     * 最近一次报告（扁平）
     */
    @Operation(summary = "期权数据日更 - 最近一次报告", description = "等同 /status 的 lastReport 字段，便于脚本读取")
    @GetMapping(value = "/lastReport")
    public Result<OptionDailyUpdateReportDTO> lastReport() {
        return Result.SUC(optionDailyUpdateService.lastReport());
    }

}