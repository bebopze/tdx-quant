package com.bebopze.tdx.quant.web;

import com.bebopze.tdx.quant.common.constant.StockTypeEnum;
import com.bebopze.tdx.quant.common.constant.tq.DividendTypeEnum;
import com.bebopze.tdx.quant.common.constant.tq.PeriodEnum;
import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.common.domain.dto.kline.KlineDTO;
import com.bebopze.tdx.quant.common.domain.dto.trade.StockSnapshotKlineDTO;
import com.bebopze.tdx.quant.common.util.ConvertUtil;
import com.bebopze.tdx.quant.service.TdxTqService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;


/**
 * 通达信 tqcenter API
 *
 * @author bebopze
 * @date 2026/9/26
 */
@RestController
@RequestMapping("/api/tdx/tq")
@Tag(name = "通达信 - TQ 数据", description = "通达信 tqcenter API")
public class TdxTqController {


    @Autowired
    private TdxTqService tdxTqService;


    @Operation(summary = "调用 TQ 方法", description = "请求体 对应 tqcenter 方法的 params")
    @PostMapping(value = "/call/{method}")
    public Result<Object> call(@PathVariable String method,
                               @RequestBody(required = false) Map<String, Object> params) {

        return Result.SUC(tdxTqService.call(method, params));
    }


    @Operation(summary = "获取历史行情")
    @GetMapping("/get_market_data")
    public Result<List<KlineDTO>> get_market_data(@Schema(description = "通达信 代码（股票/ETF/板块/期权，推荐带市场后缀[TdxTqMarketEnum]）", example = "600519.SH")
                                                  @RequestParam String code,

                                                  @Schema(description = "周期（笔/分钟/日/周/月）", example = "DAY", implementation = PeriodEnum.class)
                                                  @RequestParam PeriodEnum periodEnum,

                                                  @Schema(description = "起始日期", example = "2026-01-01")
                                                  @RequestParam(required = false) LocalDate startDate,

                                                  @Schema(description = "结束日期", example = "")
                                                  @RequestParam(required = false) LocalDate endDate,

                                                  @Schema(description = "复权类型（NONE/FRONT/BACK）", example = "", implementation = DividendTypeEnum.class)
                                                  @RequestParam(required = false, defaultValue = "FRONT") DividendTypeEnum dividendTypeEnum) {

        return Result.SUC(tdxTqService.get_market_data(code, periodEnum, startDate, endDate, dividendTypeEnum));
    }


    @Operation(summary = "读取单个实时行情")
    @GetMapping("/snapshot/quote")
    public Result<StockSnapshotKlineDTO> get_market_snapshot(@Schema(description = "通达信 代码（股票/ETF/板块/期权，推荐带市场后缀）", example = "600519.SH")
                                                             @RequestParam String code) {

        return Result.SUC(tdxTqService.get_market_snapshot(code));
    }


    @Operation(summary = "批量读取实时行情", description = "代码列表（逗号分隔）")
    @GetMapping("/snapshot/quotes")
    public Result<List<StockSnapshotKlineDTO>> get_market_snapshot_batch(@Schema(description = "通达信 代码（股票/ETF/板块/期权，推荐带市场后缀）列表（逗号分隔）", example = "000001,000002,000003")
                                                                         @RequestParam String codes) {

        List<String> codeList = ConvertUtil.str2List(codes);
        return Result.SUC(tdxTqService.get_market_snapshot_batch(codeList));
    }


    @Operation(summary = "按 股票类型（A股/ETF/港股/美股/板块），读取全部实时行情", description = "默认读取：个股、ETF、板块 和 重点大盘指数")
    @GetMapping("/snapshot/quote/all")
    public Result<List<StockSnapshotKlineDTO>> getAll(@Schema(description = "可选 股票类型，例如：A_STOCK,ETF,TDX_BLOCK（传空 -> 拉取全部类型）", example = "A_STOCK", implementation = StockTypeEnum.class)
                                                      @RequestParam(required = false) StockTypeEnum stockTypeEnum) {

        return Result.SUC(tdxTqService.getAll(stockTypeEnum));
    }


}