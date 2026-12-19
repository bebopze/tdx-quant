package com.bebopze.tdx.quant.strategy.buy.random;

import com.bebopze.tdx.quant.common.cache.BacktestCache;
import com.bebopze.tdx.quant.common.domain.dto.kline.ExtDataArrDTO;
import com.bebopze.tdx.quant.common.domain.dto.kline.ExtDataDTO;
import com.bebopze.tdx.quant.common.domain.dto.kline.KlineArrDTO;
import com.bebopze.tdx.quant.indicator.StockFun;
import com.bebopze.tdx.quant.strategy.buy.AbstractBuyStrategy;
import com.bebopze.tdx.quant.strategy.buy.BuyStrategy;
import com.bebopze.tdx.quant.strategy.buy.BuyStrategy__ConCombiner;
import com.bebopze.tdx.quant.strategy.buy.BuyStrategy__ConCombiner__TopStock;
import com.bebopze.tdx.quant.strategy.sell.BacktestSellStrategy;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.*;

import static com.bebopze.tdx.quant.common.constant.BuyStrategyEnum.涨停_SSF多_月多;
import static com.bebopze.tdx.quant.strategy.backtest.BacktestStrategy.btCompareDTO;
import static com.bebopze.tdx.quant.strategy.backtest.BacktestStrategy.btOpenBSDTO;
import static com.bebopze.tdx.quant.strategy.buy.BuyStrategy__ConCombiner__TopStock.buySignalInfo;


/**
 * 回测 - B策略（高抛低吸  ->  C_MA_偏离率）
 *
 * @author: bebopze
 * @date: 2025/5/30
 */
@Slf4j
@Component
public class BacktestBuyStrategy_Random extends AbstractBuyStrategy implements BuyStrategy {


    @Lazy
    @Autowired
    private BacktestSellStrategy backtestSellStrategy;


    @Autowired
    private BuyStrategy__ConCombiner__TopStock buyStrategy__conCombiner__topStock;


    @Override
    public String key() {
        return "Random";
    }


    /**
     * B策略   ->   强势个股
     *
     * @param buyConSet   B策略（随机组合 BUY策略     =>     从 回测结果列表 筛选出   ->   高收益 BUY策略   ->   写入 zdy   ->   用于实盘 B策略）
     * @param data
     * @param tradeDate
     * @param buy_infoMap
     * @param ztFlag      个股是否涨停： true-是；false-否（默认）；null-不过滤；
     * @return
     */
    @Override
    public Set<String> buy__topStock__codeSet(Set<String> buyConSet,
                                              BacktestCache data,
                                              LocalDate tradeDate,
                                              Map<String, String> buy_infoMap,
                                              Boolean ztFlag) {


        Set<String> buy__topStock__codeSet = Sets.newHashSet();
        data.getAllType_stockDOList(btCompareDTO.get().getBtStockType()).forEach(stockDO -> {

            String stockCode = stockDO.getCode();
            StockFun fun = data.getOrCreateStockFun(stockDO);


            KlineArrDTO klineArrDTO = fun.getKlineArrDTO();
            ExtDataArrDTO extDataArrDTO = fun.getExtDataArrDTO();
            Map<LocalDate, Integer> dateIndexMap = fun.getDateIndexMap();


            // -------------------------------------------


            // 当日 - 停牌（003005  ->  2022-10-27）
            Integer idx = dateIndexMap.get(tradeDate);

            // 过滤 停牌/新股       // TODO 个股行情指标 异常数据bug   688692（达梦数据）     kline 301条   extData 300条（首日 2024-06-12 扩展数据 缺失）
            if (idx == null || Double.isNaN(extDataArrDTO.rps50[idx]) || fun.getKlineDTOList().size() != fun.getExtDataDTOList().size()) {
                return;
            }


            // ---------------------------------------------------------------------------------------------------------


            ExtDataDTO extDataDTO = fun.getExtDataDTOList().get(idx);


            // ---------------------------------------------------------------------------------------------------------


            Map<String, Boolean> conMap = Maps.newHashMap();
            try {
                conMap = conMap(klineArrDTO, extDataArrDTO, extDataDTO, idx);
            } catch (Exception ex) {
                log.error("conMap - err     >>>     stockCode : {} , tradeDate : {} , errMsg : {}", stockCode, tradeDate, ex.getMessage(), ex);
            }


            // ---------------------------------------------------------------------------------------------------------


            // 是否买入       =>       conList   ->   全为 true
            boolean signal_B = BuyStrategy__ConCombiner.calcCon(buyConSet, conMap);


            // ---------------------------------------------------------------------------------------------------------


            // B   +   anyMatch__buyStrategy          // ❌❌❌ 年收益率 从100%  ->  10% ❌❌❌（废弃！）
            signal_B = anyMatch__buyStrategy(signal_B, extDataDTO);


            // ---------------------------------------------------------------------------------------------------------
            zt_buy(signal_B, buy__topStock__codeSet, data, tradeDate, idx, conMap, buy_infoMap, stockCode, fun, klineArrDTO, extDataArrDTO, ztFlag);
        });


        return buy__topStock__codeSet;
    }


    /**
     * 涨停B 特殊处理
     *
     * @param signal_B
     * @param buy__topStock__codeSet
     * @param data
     * @param tradeDate
     * @param idx
     * @param conMap
     * @param buy_infoMap
     * @param stockCode
     * @param fun
     * @param klineArrDTO
     * @param extDataArrDTO
     * @param ztFlag
     */
    public void zt_buy(boolean signal_B,
                       Set<String> buy__topStock__codeSet,
                       BacktestCache data,
                       LocalDate tradeDate,
                       Integer idx,
                       Map<String, Boolean> conMap,
                       Map<String, String> buy_infoMap,
                       String stockCode,
                       StockFun fun,
                       KlineArrDTO klineArrDTO,
                       ExtDataArrDTO extDataArrDTO,
                       Boolean ztFlag) {


        // ----------------------------------------- ztFlag 过滤策略 ----------------------------------------------------


        // ztFlag 策略   ->   是否过滤 涨停（true/false/不过滤）
        boolean today_涨停 = extDataArrDTO.涨停[idx];
        if (ztFlag != null && !Objects.equals(ztFlag, today_涨停)) {
            return;
        }


        // -------------------------------------------------------------------------------------------------------------


        // B + 未涨停  ->  可买入（今日[close]  ->  直接买入）
        if (signal_B && !today_涨停) {
            buy__topStock__codeSet.add(stockCode);
            buySignalInfo(buy_infoMap, stockCode, data, idx, conMap);
        }


        // B + 涨停  ->  无法买入（最简化处理：[next_close] = [next_open]，次日开盘 直接买入）
        if (signal_B && today_涨停) {


            // 下个交易日（当 回测日期 tradeDate = 最大日期时   ->   next_date 为空 [本轮回测 数据范围  ->  只加载到了 tradeDate]）
            LocalDate next_date = idx < fun.getMaxIdx() ? klineArrDTO.date[idx + 1] : null;


            // ---------------------------------------------------------------------------------------------------------


            // 今日B + 涨停     =>     今日S  ->  次日不能B
            Set<String> today__sellStockCodeSet = backtestSellStrategy.rule(btCompareDTO.get().getTopBlockStrategyEnum(), data, tradeDate, Sets.newHashSet(stockCode), Maps.newHashMap(), btCompareDTO.get());
            boolean today_S = today__sellStockCodeSet.contains(stockCode);
            if (today_S /*|| today__大盘仓位限制->等比减仓*/) {
                return;
            }


            // ---------------------------------------------------------------------------------------------------------


            // 今日B + 涨停     =>     次日 -> 开盘B
            btOpenBSDTO.get().today_date = tradeDate; // next_date=null  &&  today_date=[BS_tradeDate]     ->     也可作为 次日B 成立条件（场景：回测 最后1日 [tradeDate=最大日期] -> next_date=null，此时 根据 today_date 判断   =>   /api/backtest/update 回测更新 首日场景下 会发生 [1% 数据断档 首位相接 场景] ）
            btOpenBSDTO.get().next_date = next_date;  // next_date=[BS_tradeDate]                          ->     99% 正常 回测日期 场景（tradeDate<最大日期时，此时 根据 next_date 判断）
            btOpenBSDTO.get().open_B___stockCodeSet.add(stockCode);
            btOpenBSDTO.get().open_B___buy_infoMap.put(stockCode, 涨停_SSF多_月多.getDesc());
        }
    }


    public Map<String, Boolean> conMap(KlineArrDTO klineArrDTO,
                                       ExtDataArrDTO extDataArrDTO,
                                       ExtDataDTO extDataDTO,
                                       Integer idx) {


        // -------------------------------------------------------------------------------------------------------------


        // boolean 类型组装
        Map<String, Boolean> conMap = BuyStrategy__ConCombiner__TopStock.convertExtDataDTO(extDataDTO);


        // -------------------------------------------------------------------------------------------------------------
        //                          补充 convertExtDataDTO     ->     未组装的 con
        // -------------------------------------------------------------------------------------------------------------


        // -------------------------------------------------------------------------------------------------------------


        double 中期涨幅N250 = extDataArrDTO.中期涨幅N250[idx];
        conMap.put("中期涨幅N250<150", 中期涨幅N250 < 150);
        conMap.put("中期涨幅N250<350", 中期涨幅N250 < 350);
        conMap.put("中期涨幅N250<700", 中期涨幅N250 < 700);
        conMap.put("中期涨幅N250<1500", 中期涨幅N250 < 1500);


        // ------------------------------------------ 百日新高 ----------------------------------------------------------


        boolean 百日新高 = false;
        for (int i = 0; i < 10; i++) {
            int n_Idx = idx - i;
            if (n_Idx < 0) {
                break;
            }

            // 近10日内 N100日新高   +   （今日 SSF多   ||   今日 MA20多）
            if (extDataArrDTO.N100日新高[n_Idx] && (extDataArrDTO.SSF多[idx] || extDataArrDTO.MA20多[idx])) {
                百日新高 = true;
                break;
            }
        }


        // -------------------------------------------------------------------------------------------------------------


        // MA200多  =  C>MA200  &&  MA200>prev_MA200
        boolean MA200多 = idx > 0 && klineArrDTO.close[idx] >= extDataArrDTO.MA200[idx]
                && extDataArrDTO.MA200[idx] >= extDataArrDTO.MA200[idx - 1];

        boolean MA250多 = idx > 0 && klineArrDTO.close[idx] >= extDataArrDTO.MA250[idx]
                && extDataArrDTO.MA250[idx] >= extDataArrDTO.MA250[idx - 1];


        boolean 上MA200 = klineArrDTO.close[idx] >= extDataArrDTO.MA200[idx];
        boolean 上MA250 = klineArrDTO.close[idx] >= extDataArrDTO.MA250[idx];


        conMap.put("MA200多", MA200多);
        conMap.put("MA250多", MA250多);
        conMap.put("上MA200", 上MA200);
        conMap.put("上MA250", 上MA250);


        // ------------------------------------------- 低吸 -------------------------------------------------------------


        double C_短期MA_偏离率 = extDataDTO.getC_短期MA_偏离率();
        double C_中期MA_偏离率 = extDataDTO.getC_中期MA_偏离率();
        double C_长期MA_偏离率 = extDataDTO.getC_长期MA_偏离率();
        conMap.put("C_短期MA_偏离率<5", Math.abs(C_短期MA_偏离率) < 5);
        conMap.put("C_中期MA_偏离率<5", Math.abs(C_中期MA_偏离率) < 5);
        conMap.put("C_长期MA_偏离率<5", Math.abs(C_长期MA_偏离率) < 5);


        // ------------------------------------------- 限高 -------------------------------------------------------------


        double 中期涨幅 = extDataArrDTO.中期涨幅N20[idx];


        conMap.put("中期涨幅<35", 中期涨幅 < 35);
        conMap.put("中期涨幅<50", 中期涨幅 < 50);
        conMap.put("中期涨幅<100", 中期涨幅 < 100);


        // -------------------------------------------------------------------------------------------------------------


        return conMap;
    }


    /**
     * 是否需要匹配 牛股 任一经典买点（ 牛市__topStock__B_signal___code_date_map.txt   ->   任一买点 ）
     *
     * @param signal_B
     * @param extDataDTO
     * @return
     */
    public boolean anyMatch__buyStrategy(boolean signal_B, ExtDataDTO extDataDTO) {
        if (btCompareDTO.get().isAnyMatch__topStock_buyStrategy()) {
            signal_B = signal_B && buyStrategy__conCombiner__topStock.anyMatch__buyStrategy(extDataDTO);
        }

        return signal_B;
    }


}