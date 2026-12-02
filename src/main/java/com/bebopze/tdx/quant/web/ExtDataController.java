package com.bebopze.tdx.quant.web;

import com.bebopze.tdx.quant.common.constant.UpdateTypeEnum;
import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.service.ExtDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;


/**
 * 扩展数据（自定义指标）计算  -  个股/板块
 *
 * @author: bebopze
 * @date: 2025/5/24
 */
@RestController
@RequestMapping("/api/extData")
@Tag(name = "扩展数据（自定义指标） 计算", description = "自定义指标 - 个股/板块")
public class ExtDataController {


    @Autowired
    private ExtDataService extDataService;


    @Operation(summary = "个股/ETF/板块 - 扩展数据 计算", description = "（RPS/中期涨幅/高位爆量上影大阴/月多/RPS三线红/N日新高/均线预萌出/均线萌出/大均线多头/MA20多/MA20空/SSF多/SSF空）")
    @GetMapping(value = "/refreshExtDataAll")
    public Result<Void> refreshExtDataAll(@Schema(description = "更新类型：1-近N日更新（默认 近500日）；2-历史更新（更新 his -> 会附带更新 nd）；", example = "2")
                                          @RequestParam(required = false, defaultValue = "2") int updateType) {

        extDataService.refreshExtDataAll(UpdateTypeEnum.getByType(updateType));
        return Result.SUC();
    }


    @Operation(summary = "个股/ETF - 扩展数据 计算", description = "（RPS/中期涨幅/高位爆量上影大阴/月多/RPS三线红/N日新高/均线预萌出/均线萌出/大均线多头/MA20多/MA20空/SSF多/SSF空）")
    @GetMapping(value = "/stock/calc")
    public Result<Void> calcStockExtData(@Schema(description = "更新类型：1-近N日更新（默认 近500日）；2-历史更新（更新 his -> 会附带更新 nd）；", example = "2")
                                         @RequestParam(required = false, defaultValue = "2") int updateType,

                                         @Schema(description = "股票类型：1-A股；2-ETF；11-港股；12-美股；", example = "1")
                                         @RequestParam Integer stockType) {

        extDataService.calcStockExtData(UpdateTypeEnum.getByType(updateType), stockType);
        return Result.SUC();
    }


    @Operation(summary = "板块 - 扩展数据 计算", description = "（RPS/中期涨幅/高位爆量上影大阴/月多/RPS三线红/N日新高/均线预萌出/均线萌出/大均线多头/MA20多/MA20空/SSF多/SSF空）")
    @GetMapping(value = "/block/calc")
    public Result<Void> calcBlockExtData(@Schema(description = "更新类型：1-近N日更新（默认 近500日）；2-历史更新（更新 his -> 会附带更新 nd）；", example = "2")
                                         @RequestParam(required = false, defaultValue = "2") int updateType) {

        extDataService.calcBlockExtData(UpdateTypeEnum.getByType(updateType));
        return Result.SUC();
    }


    @Operation(summary = "期权标的 - 扩展数据 计算", description = "（RPS/中期涨幅/高位爆量上影大阴/月多/RPS三线红/N日新高/均线预萌出/均线萌出/大均线多头/MA20多/MA20空/SSF多/SSF空）")
    @GetMapping(value = "/optionUnderlying/calc")
    public Result<Void> calcOptionUnderlyingExtData() {
        extDataService.calcOptionUnderlyingExtData();
        return Result.SUC();
    }


    @Operation(summary = "期权 - 扩展数据 计算", description = "（RPS/中期涨幅/高位爆量上影大阴/月多/RPS三线红/N日新高/均线预萌出/均线萌出/大均线多头/MA20多/MA20空/SSF多/SSF空）")
    @GetMapping(value = "/option/calc")
    public Result<Void> calcOptionExtData(@Schema(description = "更新类型：1-短期更新（当日 -> 未过期合约）；2-历史更新（全量更新 his -> 全量合约）；", example = "2")
                                          @RequestParam(required = false, defaultValue = "2") int updateType) {

        extDataService.calcOptionExtData(UpdateTypeEnum.getByType(updateType));
        return Result.SUC();
    }

}