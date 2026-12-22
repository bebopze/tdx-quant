package com.bebopze.tdx.quant.web;

import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.dal.entity.ObtCloseRecordDO;
import com.bebopze.tdx.quant.dal.entity.ObtDailyEquityDO;
import com.bebopze.tdx.quant.dal.entity.ObtSignalEventDO;
import com.bebopze.tdx.quant.dal.entity.ObtTaskDO;
import com.bebopze.tdx.quant.dal.entity.ObtTaskLogDO;
import com.bebopze.tdx.quant.dal.entity.ObtTradeDO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPageDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPositionPageDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsStatsDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsSubmitDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsBatchDeleteDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsTaskDetailDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsUnderlyingMetaDTO;
import com.bebopze.tdx.quant.service.OptionBacktestService;
import com.bebopze.tdx.quant.optionbs.OptionBtParams;
import com.bebopze.tdx.quant.optionbs.OptionBtRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;


/**
 * 期权 BS 回测 API
 *
 * @author bebopze
 * @date 2026/11/26
 */
@RestController
@RequestMapping("/api/option/backtest")
@Tag(name = "期权BS回测", description = "中期顶底信号 · ETF/指数期权 BS 回测")
public class OptionBacktestController {


    @Autowired
    private OptionBacktestService service;

    @Autowired
    private OptionBtRepository repo;


    @Operation(summary = "创建并异步执行回测")
    @PostMapping("/run")
    public Result<OptionBsSubmitDTO> run(@RequestBody OptionBtParams params) {
        return Result.SUC(service.submit(params));
    }

    @Operation(summary = "回测记录分页")
    @GetMapping("/page")
    public Result<OptionBsPageDTO<ObtTaskDO>> page(@RequestParam(defaultValue = "1") int page,
                                                   @RequestParam(defaultValue = "100") int size,
                                                   @RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) Integer status,
                                                   @RequestParam(required = false) String signalMode,
                                                   @RequestParam(required = false) String underlyingCode,
                                                   @RequestParam(required = false) String startDate,
                                                   @RequestParam(required = false) String endDate,
                                                   @RequestParam(defaultValue = "totalReturn") String sortBy,
                                                   @RequestParam(defaultValue = "desc") String sortDir) {

        return Result.SUC(service.page(page, size, keyword, status, signalMode, underlyingCode, startDate, endDate, sortBy, sortDir));
    }

    @Operation(summary = "任务详情")
    @GetMapping("/{id}")
    public Result<OptionBsTaskDetailDTO> detail(@PathVariable long id) {
        OptionBsTaskDetailDTO m = service.detail(id);
        return m == null ? Result.ERR("任务不存在") : Result.SUC(m);
    }

    @Operation(summary = "统计 / 风险 / 月度 / 归因")
    @GetMapping("/{id}/stats")
    public Result<OptionBsStatsDTO> stats(@PathVariable long id,
                                          @RequestParam(required = false) String from,
                                          @RequestParam(required = false) String to) {

        return Result.SUC(service.stats(id, from, to));
    }

    @Operation(summary = "净值曲线")
    @GetMapping("/{id}/equity")
    public Result<List<ObtDailyEquityDO>> equity(@PathVariable long id,
                                                 @RequestParam(required = false) String from,
                                                 @RequestParam(required = false) String to) {
        return Result.SUC(service.equity(id, from, to));
    }

    @Operation(summary = "每日持仓")
    @GetMapping("/{id}/positions")
    public Result<OptionBsPositionPageDTO> positions(@PathVariable long id,
                                                     @RequestParam(required = false) String date,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "100") int size) {

        return Result.SUC(service.positions(id, date, page, size));
    }

    @Operation(summary = "每日交易")
    @GetMapping("/{id}/trades")
    public Result<OptionBsPageDTO<ObtTradeDO>> trades(@PathVariable long id,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "100") int size,
                                                      @RequestParam(required = false) String type,
                                                      @RequestParam(required = false) String reason,
                                                      @RequestParam(required = false) String optionCode,
                                                      @RequestParam(required = false) String from,
                                                      @RequestParam(required = false) String to) {

        return Result.SUC(service.trades(id, page, size, type, reason, optionCode, from, to));
    }

    @Operation(summary = "每日清仓")
    @GetMapping("/{id}/closes")
    public Result<OptionBsPageDTO<ObtCloseRecordDO>> closes(@PathVariable long id,
                                                            @RequestParam(defaultValue = "1") int page,
                                                            @RequestParam(defaultValue = "100") int size,
                                                            @RequestParam(required = false) String reason,
                                                            @RequestParam(required = false) String from,
                                                            @RequestParam(required = false) String to) {

        return Result.SUC(service.closes(id, page, size, reason, from, to));
    }

    @Operation(summary = "信号事件")
    @GetMapping("/{id}/signals")
    public Result<List<ObtSignalEventDO>> signals(@PathVariable long id) {
        return Result.SUC(service.signals(id));
    }

    @Operation(summary = "运行日志")
    @GetMapping("/{id}/logs")
    public Result<List<ObtTaskLogDO>> logs(@PathVariable long id,
                                           @RequestParam(defaultValue = "200") int limit) {

        return Result.SUC(service.logs(id, limit));
    }

    @Operation(summary = "标的元数据（创建页）")
    @GetMapping("/underlyings")
    public Result<List<OptionBsUnderlyingMetaDTO>> underlyings() {
        return Result.SUC(service.underlyings());
    }

    @Operation(summary = "取消任务")
    @PostMapping("/{id}/cancel")
    public Result<String> cancel(@PathVariable long id) {
        service.cancel(id);
        return Result.SUC("CANCELED");
    }

    @Operation(summary = "收藏 / 取消收藏")
    @PostMapping("/{id}/favorite")
    public Result<String> favorite(@PathVariable long id, @RequestParam int flag) {
        repo.favorite(id, flag);
        return Result.SUC("OK");
    }

    @Operation(summary = "彻底删除（含全部关联表记录）")
    @DeleteMapping("/{id}")
    public Result<String> delete(@PathVariable long id) {
        repo.deleteCascade(id);
        return Result.SUC("OK");
    }

    @Operation(summary = "批量彻底删除（含全部关联表记录）", description = "ids 为任务 ID 列表，单次最多 500 个；重复 ID 自动去重；同一事务内删除子表与主表")
    @PostMapping("/batch-delete")
    public Result<Integer> batchDelete(@RequestBody OptionBsBatchDeleteDTO req) {
        if (req == null || req.getIds() == null || req.getIds().isEmpty()) {
            throw new IllegalArgumentException("请选择要删除的回测任务");
        }
        List<Long> ids = req.getIds().stream().filter(id -> id != null && id > 0).distinct().toList();
        if (ids.isEmpty()) throw new IllegalArgumentException("请选择要删除的回测任务");
        if (ids.size() > 500) throw new IllegalArgumentException("单次最多删除500个回测任务");
        return Result.SUC(repo.deleteCascadeBatch(ids));
    }

    @Operation(summary = "导出 CSV")
    @GetMapping("/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable long id,
                                         @RequestParam(defaultValue = "equity") String type) {

        String csv = service.exportCsv(id, type);
        String name = "option-bs-" + id + "-" + type + "-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + ".csv";

        return ResponseEntity.ok()
                             .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                             .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                             .body(csv.getBytes(StandardCharsets.UTF_8));
    }


}
