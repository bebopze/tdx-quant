package com.bebopze.tdx.quant.web;

import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.common.domain.dto.market.MarketCycleDTO;
import com.bebopze.tdx.quant.common.domain.dto.market.MarketCyclePhaseDTO;
import com.bebopze.tdx.quant.dal.entity.QaMarketMidCycleDO;
import com.bebopze.tdx.quant.service.MarketService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;


/**
 * 大盘量化         -           MA50占比 / 月多占比 / 板块-月多占比 / 新高-新低 / 板块-BS占比（左侧试仓/左侧买/右侧买/强势卖出/左侧卖/右侧卖） / ... / 大盘顶底
 *
 * @author: bebopze
 * @date: 2025/7/13
 */
@RestController
@RequestMapping("/api/market")
@Tag(name = "大盘量化", description = "MA50占比 / 月多占比 / 板块-月多占比 / 新高-新低 / 板块-BS占比（左侧试仓/左侧买/右侧买/强势卖出/左侧卖/右侧卖） / ... / 大盘顶底")
public class MarketController {


    @Autowired
    private MarketService marketService;


    /**
     * 大盘量化 - 导入
     *
     * @return
     */
    @Operation(summary = "大盘量化 - 导入", description = "大盘量化 - 导入")
    @GetMapping(value = "/marketMidCycle/import")
    public Result<Void> importMA50Rate() {
        marketService.importMarketMidCycle();
        return Result.SUC();
    }


    /**
     * 大盘量化 - info
     *
     * @return
     */
    @Operation(summary = "大盘量化 - info", description = "大盘量化 - info")
    @GetMapping(value = "/marketMidCycle/info")
    public Result<QaMarketMidCycleDO> marketInfo(@Schema(description = "查询日期（不传 = 今天）")
                                                 @RequestParam(required = false) LocalDate date) {

        date = date == null ? LocalDate.now() : date;
        return Result.SUC(marketService.marketInfo(date));
    }


    /**
     * 查询日期所属的大盘中期周期（底 -> 顶 / 顶 -> 底）
     *
     * @param date 查询日期（不传 = 今天）
     * @return 顶/底枢轴日期；具体指数/ETF/期权高低点由前端在 K 线内二次计算
     */
    @Operation(summary = "大盘中期周期 - 区间列表", description = "返回 qa_market_mid_cycle 的底/顶枢轴区间，供回测详情页切换大盘中期来源")
    @GetMapping(value = "/marketMidCycle/phases")
    public Result<List<MarketCyclePhaseDTO>> marketPhases(@RequestParam(required = false) LocalDate startDate,
                                                          @RequestParam(required = false) LocalDate endDate) {

        return Result.SUC(marketService.marketPhases(startDate, endDate));
    }


    @Operation(summary = "大盘中期周期 - 当前区间", description = "返回查询日期所属的 底->顶 / 顶->底 枢轴区间")
    @GetMapping(value = "/marketMidCycle/current")
    public Result<MarketCycleDTO> currentCycle(@Schema(description = "查询日期（不传 = 今天）")
                                               @RequestParam(required = false) LocalDate date) {

        date = date == null ? LocalDate.now() : date;
        return Result.SUC(marketService.currentCycle(date));
    }


}