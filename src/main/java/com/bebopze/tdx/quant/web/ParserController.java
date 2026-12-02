package com.bebopze.tdx.quant.web;

import com.bebopze.tdx.quant.common.constant.UpdateTypeEnum;
import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.service.KlineService;
import com.bebopze.tdx.quant.service.TdxDataParserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Set;


/**
 * 通达信 - 数据初始化（个股/ETF-板块-大盘   关联关系 / 行情）   ->   解析入库
 *
 * @author: bebopze
 * @date: 2025/5/7
 */
@RestController
@RequestMapping("/api/parser/tdxdata")
@Tag(name = "通达信 - 数据初始化", description = "（个股/ETF-板块-大盘   关联关系 / 行情）   ->   解析入库")
public class ParserController {


    @Autowired
    private TdxDataParserService tdxDataParserService;

    @Autowired
    private KlineService klineService;


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 通达信 - （股票/板块/自定义板块）数据初始化   一键导入     +     Kline/ext_data 解析入库
     *
     * @return
     */
    @Operation(summary = "通达信 - （股票/板块/自定义板块）数据初始化   一键导入     +     Kline/ext_data 解析入库",
            description = "通达信 - （股票/板块/自定义板块）数据初始化   一键导入     +     Kline/ext_data 解析入库")
    @GetMapping(value = "/importAll")
    public Result<Void> importAll() {
        tdxDataParserService.importAll();
        return Result.SUC();
    }


    /**
     * 通达信 - 板块/个股/ETF/自定义板块/关联关系   ->   一键 初始化/刷新
     *
     * @return
     */
    @Operation(summary = "通达信 - 板块/个股/ETF/自定义板块/关联关系   ->   一键 初始化/刷新",
            description = "通达信 - 板块/个股/ETF/自定义板块/关联关系   ->   一键 初始化/刷新")
    @GetMapping(value = "/importAll/blockRelaStock")
    public Result<Void> importAll__blockRelaStock() {
        tdxDataParserService.importAll__blockRelaStock();
        return Result.SUC();
    }


    /**
     * 通达信 - 数据解析 入库
     *
     * @return
     */
    @Operation(summary = "通达信（cfg + dat） - 解析入库", description = "通达信 - 解析入库")
    @GetMapping(value = "/import/blockCfg")
    public Result<Void> importTdxBlockCfg() {
        tdxDataParserService.importTdxBlockCfg();
        return Result.SUC();
    }


    @Operation(summary = "通达信（板块导出 - 系统板块） - 解析入库", description = "通达信（板块导出 - 系统板块） - 解析入库")
    @GetMapping(value = "/import/blockReport")
    public Result<Void> importBlockReport() {
        tdxDataParserService.importBlockReport();
        return Result.SUC();
    }

    @Operation(summary = "通达信（板块导出 - 自定义板块） - 解析入库", description = "通达信（板块导出 - 自定义板块） - 解析入库")
    @GetMapping(value = "/import/blockNewReport")
    public Result<Object> importBlockNewReport() {
        tdxDataParserService.importBlockNewReport();
        return Result.SUC();
    }


    @Operation(summary = "ETF导入 - 自定义板块（行业ETF）", description = "ETF导入 - 自定义板块（行业ETF）")
    @GetMapping(value = "/import/ETF")
    public Result<Object> importETF() {
        tdxDataParserService.importETF();
        return Result.SUC();
    }


    @Operation(summary = "导入 - 自定义板块（港股）", description = "导入 - 自定义板块（港股）")
    @GetMapping(value = "/import/hkStock")
    public Result<Object> importHkStock() {
        tdxDataParserService.importHkStock();
        return Result.SUC();
    }


    @Operation(summary = "导入 - 自定义板块（美股）", description = "导入 - 自定义板块（美股）")
    @GetMapping(value = "/import/usStock")
    public Result<Object> importUsStock() {
        tdxDataParserService.importUsStock();
        return Result.SUC();
    }


    @Operation(summary = "导入 - 期权标的（ETF期权标的/股指期权标的）", description = "导入 - 期权标的（ETF期权标的/股指期权标的）")
    @GetMapping(value = "/import/optionUnderlying")
    public Result<Object> importOptionUnderlying() {
        tdxDataParserService.importOptionUnderlying();
        return Result.SUC();
    }


    @Operation(summary = "导入 - 期权", description = "导入 - 期权")
    @GetMapping(value = "/import/option")
    public Result<Object> importOption() {
        tdxDataParserService.importOption();
        return Result.SUC();
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 通达信 - 盘后 行情数据（个股/ETF/板块）   一键更新
     *
     * @return
     */
    @Operation(summary = "盘后行情（个股/ETF/板块） - 一键刷新", description = "盘后行情（个股/ETF/板块） - 一键刷新")
    @GetMapping(value = "/refresh/klineAll")
    public Result<Void> refreshKlineAll(@Schema(description = "更新类型：1-近N日更新（默认 近500日）；2-历史更新（更新 his -> 会附带更新 nd）；", example = "2")
                                        @RequestParam(required = false, defaultValue = "2") int updateType) {

        klineService.refreshKlineAll(UpdateTypeEnum.getByType(updateType));
        return Result.SUC();
    }

    /**
     * 通达信 - 实时行情（个股/ETF/板块）   一键更新
     *
     * @return
     */
    @Operation(summary = "实时行情（个股/ETF/板块） - 一键刷新", description = "实时行情（个股/ETF/板块） - 一键刷新")
    @GetMapping(value = "/refresh/refreshKlineAll__lastDay")
    public Result<Void> refreshKlineAll__lastDay() {
        klineService.refreshKlineAll__lastDay();
        return Result.SUC();
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Operation(summary = "板块 盘后行情（指定） - 解析入库", description = "板块 盘后行情（指定） - 解析入库")
    @GetMapping(value = "/fill/blockKline")
    public Result<Void> fillBlockKline(@Schema(description = "板块代码", example = "880515")
                                       @RequestParam String blockCode,

                                       @Schema(description = "更新类型：1-近N日更新（默认 近500日）；2-历史更新（更新 his -> 会附带更新 nd）；", example = "2")
                                       @RequestParam(required = false, defaultValue = "2") int updateType) {

        klineService.fillBlockKline(blockCode, UpdateTypeEnum.getByType(updateType));
        return Result.SUC();
    }

    @Operation(summary = "板块 盘后行情（全部） - 解析入库", description = "板块 盘后行情（全部） - 解析入库")
    @GetMapping(value = "/fill/blockKlineAll")
    public Result<Void> fillBlockKlineAll(@Schema(description = "更新类型：1-近N日更新（默认 近500日）；2-历史更新（更新 his -> 会附带更新 nd）；", example = "2")
                                          @RequestParam(required = false, defaultValue = "2") int updateType) {

        klineService.fillBlockKlineAll(UpdateTypeEnum.getByType(updateType));
        return Result.SUC();
    }

    @Operation(summary = "板块 实时行情（全部） - 解析入库（仅最新一日）", description = "板块 实时行情（全部） - 解析入库（仅最新一日）")
    @GetMapping(value = "/fill/fillBlockKlineAll__lastDay")
    public Result<Void> fillBlockKlineAll__lastDay() {
        klineService.fillBlockKlineAll__lastDay();
        return Result.SUC();
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Operation(summary = "个股/ETF 盘后行情（指定） - 拉取解析入库", description = "个股/ETF 盘后行情（指定） - 拉取解析入库")
    @GetMapping(value = "/fill/stockKline")
    public Result<Void> fillStockKline(@Schema(description = "股票代码（个股/ETF）", example = "300059")
                                       @RequestParam(defaultValue = "300059") String stockCode,

                                       @Schema(description = "更新类型：1-近N日更新（默认 近500日）；2-历史更新（更新 his -> 会附带更新 nd）；", example = "2")
                                       @RequestParam(required = false, defaultValue = "2") int updateType) {

        klineService.fillStockKline(stockCode, UpdateTypeEnum.getByType(updateType));
        return Result.SUC();
    }

    @Operation(summary = "个股/ETF 盘后行情（全部） - 拉取解析入库", description = "个股/ETF 盘后行情（全部） - 拉取解析入库")
    @GetMapping(value = "/fill/stockKlineAll")
    public Result<Void> fillStockKlineAll(@Schema(description = "更新类型：1-近N日更新（默认 近500日）；2-历史更新（更新 his -> 会附带更新 nd）；", example = "2")
                                          @RequestParam(required = false, defaultValue = "2") int updateType) {

        klineService.fillStockKlineAll(UpdateTypeEnum.getByType(updateType));
        return Result.SUC();
    }

    @Operation(summary = "个股/ETF 实时行情（全部） - 拉取解析入库", description = "个股/ETF 实时行情（全部） - 拉取解析入库")
    @GetMapping(value = "/fill/fillStockKlineAll__lastDay")
    public Result<Void> fillStockKlineAll__lastDay() {
        klineService.fillStockKlineAll__lastDay();
        return Result.SUC();
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Operation(summary = "期权标的 盘后行情 [不复权（期权回测 -> 必须用 不复权）] （指定） - 拉取解析入库",
            description = "期权标的 盘后行情 [不复权（期权回测 -> 必须用 不复权）] （指定） - 拉取解析入库")
    @GetMapping(value = "/fill/fillOptionUnderlyingKline")
    public Result<Void> fillOptionUnderlyingKline(@Schema(description = "期权标的代码（不能带后缀 .SH / .SZ / .CFF）", example = "IM1000")
                                                  @RequestParam(defaultValue = "588000") String optionUnderlyingCode) {

        klineService.fillOptionUnderlyingKline(optionUnderlyingCode);
        return Result.SUC();
    }


    @Operation(summary = "期权标的 盘后行情（全部） - 拉取解析入库", description = "期权标的 盘后行情（全部） - 拉取解析入库")
    @GetMapping(value = "/fill/fillOptionUnderlyingKlineAll")
    public Result<Void> fillOptionUnderlyingKlineAll() {
        klineService.fillOptionUnderlyingKlineAll();
        return Result.SUC();
    }


    @Operation(summary = "期权标的 实时行情（全部） - 拉取解析入库", description = "期权标的 实时行情（全部） - 拉取解析入库")
    @GetMapping(value = "/fill/fillOptionUnderlyingKlineAll__lastDay")
    public Result<Void> fillOptionUnderlyingKlineAll__lastDay() {
        klineService.fillOptionUnderlyingKlineAll__lastDay();
        return Result.SUC();
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Operation(summary = "期权 盘后行情（指定） - 拉取解析入库", description = "期权 盘后行情（指定） - 拉取解析入库")
    @GetMapping(value = "/fill/fillOptionKline")
    public Result<Void> fillOptionKline(@Schema(description = "期权代码（不能带后缀 .SHO / .SZO / .CFFO）", example = "10011565")
                                        @RequestParam(defaultValue = "10011565") String optionCode) {

        klineService.fillOptionKline(optionCode);
        return Result.SUC();
    }


    @Operation(summary = "期权 盘后行情（全部） - 拉取解析入库", description = "期权 盘后行情（全部） - 拉取解析入库")
    @GetMapping(value = "/fill/fillOptionKlineAll")
    public Result<Void> fillOptionKlineAll() {
        klineService.fillOptionKlineAll();
        return Result.SUC();
    }


    @Operation(summary = "期权 实时行情（全部） - 拉取解析入库", description = "期权 实时行情（全部） - 拉取解析入库")
    @GetMapping(value = "/fill/fillOptionKlineAll__lastDay")
    public Result<Void> fillOptionKlineAll__lastDay() {
        klineService.fillOptionKlineAll__lastDay();
        return Result.SUC();
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Operation(summary = "通达信 数据导入 - check（kline + ext_data）", description = "通达信 数据导入 - check（kline + ext_data）")
    @GetMapping(value = "/importAll/check")
    public Result<Map<String, List<String>>> importAll_check() {
        return Result.SUC(klineService.importAll_check());
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 交易所 - 股票代码 前缀
     *
     * @return
     */
    @Operation(summary = "交易所 - 股票代码 前缀", description = "交易所 - 股票代码 前缀")
    @GetMapping(value = "/market-stockCodePrefixList")
    public Result<Map<String, Set<String>>> market_stockCodePrefixList(@Schema(description = "股票类型：1-A股；2-ETF；3-板块；", example = "1")
                                                                       @RequestParam(required = false, defaultValue = "1") int type,

                                                                       @Schema(description = "前N位", example = "2")
                                                                       @RequestParam(required = false, defaultValue = "2") int N) {

        return Result.SUC(tdxDataParserService.marketRelaStockCodePrefixList(type, N));
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Deprecated
    @Operation(summary = "实时[最新一日] 板块行情（全部） - 实时计算 + 解析入库", description = "实时[最新一日] 板块行情（全部） - 实时计算 + 解析入")
    @GetMapping(value = "/calcAndFill/blockKlineAll")
    public Result<Void> calcAndFillBlockKlineAll() {
        tdxDataParserService.calcAndFillBlockKlineAll();
        return Result.SUC();
    }


}