package com.bebopze.tdx.quant.backtest.v2.task;

import com.bebopze.tdx.quant.common.domain.dto.kline.KlineDTO;
import com.bebopze.tdx.quant.dal.entity.BtTradeRecordDO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;


/**
 * 个股 K 线 + 当前回测的 B/S 标记。
 */
@Data
@Schema(name = "BtV2StockKlineDTO", description = "个股K线+B/S标记")
public class BtV2StockKlineDTO {


    private String stockCode;
    private String stockName;
    private List<KlineDTO> klineList = new ArrayList<>();
    private List<BtTradeRecordDO> tradeList = new ArrayList<>();

}