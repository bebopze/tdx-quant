package com.bebopze.tdx.quant.web;

import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.common.domain.dto.option.MonthOptionDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionBothDownDateDTO;
import com.bebopze.tdx.quant.common.domain.dto.base.OptionDTO;
import com.bebopze.tdx.quant.common.domain.dto.base.OptionEtfInfoDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionKlineDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionUnderlyingDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionUnderlyingKlineDTO;
import com.bebopze.tdx.quant.service.OptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;


/**
 * 期权行情
 *
 * @author: bebopze
 * @date: 2026/11/16
 */
@RestController
@RequestMapping("/api/option")
@Tag(name = "期权行情", description = "期权行情")
public class OptionController {


    @Autowired
    private OptionService optionService;


    /**
     * 期权 T型报价（指定日期 -> 合约分组列表：合约月份 - 认购列表/认沽列表）
     *
     * @param underlyingCode 标的code（不传 = 全部标的；T型报价 建议指定，如 510050 / 510300）
     * @param date           指定日期（不传 = 今天）
     * @return 月份分组列表
     */
    @Operation(summary = "期权 T型报价（指定日期 -> 合约月份 - 认购列表/认沽列表）",
            description = "行情取自 base_option.kline_his 中该日期当日（或之前最近一根）的日K；" +
                    "含 行权价对齐列表、月度统计（成交量/成交额/PCR）、派生指标（内在价值/时间价值/平值/杠杆）")
    @GetMapping(value = "/listOptionInDate")
    public Result<List<MonthOptionDTO>> listOptionInDate(@Schema(description = "标的证券code（空 = 全部标的）", example = "510300")
                                                         @RequestParam(required = false, defaultValue = "") String underlyingCode,

                                                         @Schema(description = "日期", example = "2026-10-01")
                                                         @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate date) {

        return Result.SUC(optionService.listOptionInDate(underlyingCode, date));
    }


    /**
     * 认购/认沽 双跌、双涨 日期列表（按日期聚合）
     *
     * <p>
     * 标的上涨：认购、认沽同时下跌的配对数占比 > 阈值；
     * 标的下跌：认购、认沽同时上涨的配对数占比 > 阈值；
     * 标的平盘不命中。方向为空时同时包含上涨、下跌两种情形。
     *
     * @param startDate           开始日期（空 = 不限）
     * @param endDate             结束日期（空 = 不限）
     * @param underlyingDirection 标的涨跌方向：空 = 上涨+下跌；UP/上涨；DOWN/下跌
     * @param threshold           共用默认阈值（%）；upThreshold/downThreshold 未传时使用，默认 60
     * @param upThreshold         标的上涨日双跌占比阈值（%），不传则取 threshold
     * @param downThreshold       标的下跌日双涨占比阈值（%），不传则取 threshold
     * @param nearMonths          合约月份近N期：1=当期，2=当期+次级，3=当期+次级+次2级，4=再加次3级；默认 1
     * @return 命中的日期列表（日期倒序）
     */
    @Operation(summary = "认购/认沽同向变动日期（标的上涨看双跌、标的下跌看双涨）",
            description = "同一标的、同一到期月份、同一行权价、同一合约乘数（区分标准/除权调整系列），认购与认沽两腿为一组配对。" +
                    "标的上涨日：两腿当日收盘价均低于上一交易日收盘价（双跌）的配对占比 > upThreshold（默认60%）才命中；" +
                    "标的下跌日：两腿当日收盘价均高于上一交易日收盘价（双涨）的配对占比 > downThreshold（默认60%）才命中；标的平盘不命中。" +
                    "underlyingDirection 为空表示同时包含标的上涨+下跌；nearMonths 按当日实际挂牌月份升序取近N期（默认1，范围1-4）。" +
                    "只统计当日两腿都有日K的合约；" +
                    "上市首日无前收盘价的合约计入分母但不计为涨跌；日期范围为空表示不限时间段；结果按日期倒序。")
    @GetMapping(value = "/bothDownDates")
    @Deprecated
    public Result<List<OptionBothDownDateDTO>> bothDownDates(@Schema(description = "开始日期（yyyy-MM-dd；空 = 不限）", example = "2026-01-01")
                                                             @RequestParam(required = false) LocalDate startDate,

                                                             @Schema(description = "结束日期（yyyy-MM-dd；空 = 不限）", example = "2026-12-31")
                                                             @RequestParam(required = false) LocalDate endDate,

                                                             @Schema(description = "标的涨跌方向：空 = 上涨+下跌；UP（上涨）；DOWN（下跌）", example = "UP")
                                                             @RequestParam(required = false) String underlyingDirection,

                                                             @Schema(description = "合约月份近N期（按当日实际挂牌月份升序）：1=当期；2=当期+次级；3=再加次2级；4=再加次3级；默认 1，范围 1-4", example = "1")
                                                             @RequestParam(required = false, defaultValue = "1") Integer nearMonths,

                                                             @Schema(description = "标的上涨日双跌配对数占比阈值（%）；不传则使用 threshold；默认 60，范围 0-100", example = "60")
                                                             @RequestParam(required = false) BigDecimal upThreshold,

                                                             @Schema(description = "标的下跌日双涨配对数占比阈值（%）；不传则使用 threshold；默认 60，范围 0-100", example = "60")
                                                             @RequestParam(required = false) BigDecimal downThreshold,

                                                             @Schema(description = "共用默认阈值（%）；upThreshold/downThreshold 未传时使用；默认 60，范围 0-100", example = "60")
                                                             @RequestParam(required = false, defaultValue = "60") BigDecimal threshold) {


        BigDecimal up = upThreshold != null ? upThreshold : threshold;
        BigDecimal down = downThreshold != null ? downThreshold : threshold;

        return Result.SUC(optionService.listBothDownDates(startDate, endDate, up, down, underlyingDirection, nearMonths));
    }


    /**
     * 期权标的列表（指定日期 存续合约的标的概况 + 标的ETF行情）
     *
     * @param date 指定日期（不传 = 今天）
     * @return 标的列表
     */
    @Operation(summary = "期权标的列表（指定日期）", description = "指定日期 存续合约的标的概况 + 期权标的行情（收盘价/涨跌幅，取自 base_option_underlying）")
    @GetMapping(value = "/underlyingList")
    public Result<List<OptionUnderlyingDTO>> underlyingList(@Schema(description = "日期", example = "2026-10-01")
                                                            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate date) {

        return Result.SUC(optionService.listUnderlyingInDate(date));
    }


    /**
     * 单合约 K线（合约详情 / 合约K线弹窗）
     *
     * @param code 合约编码
     * @return 合约K线
     */
    @Operation(summary = "单合约 K线", description = "合约要素 + 全历史日K（用于 合约K线弹窗）")
    @GetMapping(value = "/kline")
    public Result<OptionKlineDTO> kline(@Schema(description = "期权合约编码", example = "10012853")
                                        @RequestParam String code) {

        return Result.SUC(optionService.optionKline(code));
    }


    /**
     * 期权标的 K线（所选日期 前后 N 个月，取自 base_option_underlying）
     *
     * @param underlyingCode 标的code
     * @param date           所选日期（不传 = 今天）
     * @param months         前后月份数（默认 3）
     * @return 标的K线
     */
    @Operation(summary = "期权标的 K线（所选日期 前后N个月，取自 base_option_underlying）", description = "T型报价 右上角 标的K线图；默认 前后 3 个月")
    @GetMapping(value = "/underlyingKline")
    public Result<OptionUnderlyingKlineDTO> underlyingKline(@Schema(description = "标的证券code", example = "510300")
                                                            @RequestParam String underlyingCode,

                                                            @Schema(description = "所选日期", example = "2026-10-01")
                                                            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate date,

                                                            @Schema(description = "前后月份数", example = "3")
                                                            @RequestParam(required = false, defaultValue = "3") Integer months) {

        return Result.SUC(optionService.underlyingKline(underlyingCode, date, months));
    }


    /**
     * 交易日列表（取自 标的ETF 日K，用于 日期翻页/校验）
     *
     * @param underlyingCode 标的code（不传 = 510300）
     * @param from           起始日期
     * @param to             结束日期
     * @return 交易日列表（升序）
     */
    @Operation(summary = "交易日列表", description = "取自 标的ETF 日K，用于 T型报价 的 上一交易日/下一交易日 与 日期校验")
    @GetMapping(value = "/tradeDates")
    public Result<List<LocalDate>> tradeDates(@Schema(description = "标的证券code", example = "510300")
                                              @RequestParam(required = false, defaultValue = "") String underlyingCode,

                                              @Schema(description = "起始日期", example = "2026-01-01")
                                              @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate from,

                                              @Schema(description = "结束日期", example = "2026-12-31")
                                              @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate to) {

        return Result.SUC(optionService.tradeDates(underlyingCode, from, to));
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 期权行情
     *
     * @return
     */
    @Operation(summary = "期权行情", description = "期权行情")
    @GetMapping(value = "/info")
    public Result<OptionDTO> info(@Schema(description = "期权代码", example = "10011565.SHO")
                                  @RequestParam String optionCode) {

        return Result.SUC(optionService.info(optionCode));
    }


    /**
     * 期权-现货（指数ETF/商品现货）
     *
     * @return
     */
    @Operation(summary = "期权-现货（指数ETF/商品现货）", description = "期权-现货（指数ETF/商品现货）")
    @GetMapping(value = "/blockInfo")
    public Result<OptionEtfInfoDTO> blockInfo(@Schema(description = "期权代码", example = "10011565.SHO")
                                              @RequestParam String optionCode) {

        return Result.SUC(optionService.optionEtfInfo(optionCode));
    }


}