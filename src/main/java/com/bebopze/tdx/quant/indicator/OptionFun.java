package com.bebopze.tdx.quant.indicator;

import com.bebopze.tdx.quant.common.convert.ConvertStock;
import com.bebopze.tdx.quant.common.util.DateTimeUtil;
import com.bebopze.tdx.quant.dal.entity.BaseOptionDO;
import com.google.common.collect.Maps;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.Assert;


/**
 * 基础指标   -   序列化（返回 数组）
 *
 * @author: bebopze
 * @date: 2026/12/3
 */
@Slf4j
public class OptionFun extends StockFun {


    private BaseOptionDO optionDO;


    // -----------------------------------------------------------------------------------------------------------------
    //                                            期权 - 行情数据 init
    // -----------------------------------------------------------------------------------------------------------------


    public OptionFun(BaseOptionDO optionDO) {
        this(optionDO == null ? null : optionDO.getCode(), optionDO);
    }


    public OptionFun(String code, BaseOptionDO optionDO) {
        Assert.notNull(optionDO, String.format("optionDO:[%s] is null  ->  请检查 dataCache 是否为null", code));
        long start = System.currentTimeMillis();


        // super(null);


        this.optionDO = optionDO;


        String blockName = optionDO.getName();


        // K线数据
        this.klineDTOList = optionDO.getKlineDTOList();
        // 扩展数据（预计算 指标）
        this.extDataDTOList = optionDO.getExtDataDTOList();


        // -----------------------------------------------


        this.klineArrDTO = ConvertStock.kline__dtoList2Arr(klineDTOList);
        this.extDataArrDTO = ConvertStock.extData__dtoList2Arr(extDataDTOList);


        // -----------------------------------------------

        this.date = klineArrDTO.date;

        this.open = klineArrDTO.open;
        this.high = klineArrDTO.high;
        this.low = klineArrDTO.low;
        this.close = klineArrDTO.close;

        this.vol = klineArrDTO.vol;
        this.amo = klineArrDTO.amo;


        // -----------------------------------------------


        this.rps10 = extDataArrDTO.rps10;
        this.rps20 = extDataArrDTO.rps20;
        this.rps50 = extDataArrDTO.rps50;
        this.rps120 = extDataArrDTO.rps120;
        this.rps250 = extDataArrDTO.rps250;


        // -----------------------------------------------


        this.ltgb = klineArrDTO.ltgb;
        this.zgb = klineArrDTO.zgb;


        // -----------------------------------------------


        this.dateIndexMap = Maps.newHashMap();
        for (int i = 0; i < date.length; i++) {
            this.dateIndexMap.put(date[i], i);
        }

        this.maxIdx = Math.max(0, date.length - 1);


        // --------------------------- init data


        this.code = code;
        this.name = blockName;


        this.shszQuoteSnapshotResp = null;


        ssf = extDataArrDTO.SSF;


        // -------------------------------------------------------------------------------------------------------------
        log.info("OptionFun - init     >>>     [{}-{}] , time : {}", code, name, DateTimeUtil.formatNow2Hms(start));
    }


}