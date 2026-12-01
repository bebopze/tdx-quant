package com.bebopze.tdx.quant.service.impl;

import com.alibaba.fastjson2.JSONObject;
import com.bebopze.tdx.quant.client.TdxTqAPI;
import com.bebopze.tdx.quant.client.TdxTqHttpClient;
import com.bebopze.tdx.quant.common.constant.StockTypeEnum;
import com.bebopze.tdx.quant.common.constant.tq.DividendTypeEnum;
import com.bebopze.tdx.quant.common.constant.tq.PeriodEnum;
import com.bebopze.tdx.quant.common.domain.dto.kline.KlineDTO;
import com.bebopze.tdx.quant.common.domain.dto.tq.TdxRealtimeQuoteDTO;
import com.bebopze.tdx.quant.common.domain.dto.trade.StockSnapshotKlineDTO;
import com.bebopze.tdx.quant.common.util.DateTimeUtil;
import com.bebopze.tdx.quant.common.util.NumUtil;
import com.bebopze.tdx.quant.common.util.TdxFormatCodeUtil;
import com.bebopze.tdx.quant.dal.entity.BaseBlockDO;
import com.bebopze.tdx.quant.dal.entity.BaseOptionDO;
import com.bebopze.tdx.quant.dal.entity.BaseOptionUnderlyingDO;
import com.bebopze.tdx.quant.dal.entity.BaseStockDO;
import com.bebopze.tdx.quant.dal.service.IBaseBlockService;
import com.bebopze.tdx.quant.dal.service.IBaseOptionService;
import com.bebopze.tdx.quant.dal.service.IBaseOptionUnderlyingService;
import com.bebopze.tdx.quant.dal.service.IBaseStockService;
import com.bebopze.tdx.quant.service.TdxTqService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;


/**
 * 通达信 tqcenter API（快照行情、历史行情）
 *
 *
 * <p>
 * 明确排除下单、撤单、账户、发送消息、修改板块和执行客户端命令等方法，
 * 避免通用 HTTP 入口意外扩大交易或桌面控制权限。
 * </p>
 *
 * @author: bebopze
 * @date: 2026/9/26
 */
@Slf4j
@Service
public class TdxTqServiceImpl implements TdxTqService {


    public static final List<String> SNAPSHOT_FIELDS = List.of("LastClose", "Open", "Max", "Min", "Now", "Volume", "Amount");


    @Autowired
    private IBaseStockService baseStockService;

    @Autowired
    private IBaseBlockService baseBlockService;

    @Autowired
    private IBaseOptionUnderlyingService baseOptionUnderlyingService;

    @Autowired
    private IBaseOptionService baseOptionService;


    public TdxTqServiceImpl(IBaseStockService baseStockService,
                            IBaseBlockService baseBlockService,
                            IBaseOptionUnderlyingService baseOptionUnderlyingService,
                            IBaseOptionService baseOptionService) {

        this.baseStockService = baseStockService;
        this.baseBlockService = baseBlockService;
        this.baseOptionUnderlyingService = baseOptionUnderlyingService;
        this.baseOptionService = baseOptionService;
    }


    @Override
    public JSONObject call(String method, Map<String, Object> params) {
        return TdxTqHttpClient.call(method, params == null ? Map.of() : params);
    }


    @Override
    public List<KlineDTO> get_market_data(String code,
                                          PeriodEnum periodEnum,
                                          LocalDate startDate,
                                          LocalDate endDate,
                                          DividendTypeEnum dividendTypeEnum) {

        return TdxTqAPI.get_market_data(code, periodEnum, startDate, endDate, dividendTypeEnum);
    }


    @Override
    public StockSnapshotKlineDTO get_market_snapshot(String code) {
        return TdxTqAPI.get_market_snapshot(code);
    }


    @Override
    public List<StockSnapshotKlineDTO> get_market_snapshot_batch(List<String> codes) {
        return codes.stream().map(this::get_market_snapshot).toList();
    }


    @Override
    public List<StockSnapshotKlineDTO> getAll(StockTypeEnum stockTypeEnum) {
        log.info("getAll - start     >>>     stockTypeEnum : {}", stockTypeEnum);
        long start = System.currentTimeMillis();


        // -------------------------------------------------------------------------------------------------------------


        List<String> codes = List.of();
        if (stockTypeEnum == null) {
            codes = baseStockService.listAllSimple().stream().map(BaseStockDO::getCode).collect(Collectors.toList());
            codes.addAll(baseBlockService.listAllSimple().stream().map(BaseBlockDO::getCode).toList());
            codes.addAll(baseOptionUnderlyingService.listAllSimple().stream().map(BaseOptionUnderlyingDO::getCode).toList());
            codes.addAll(baseOptionService.listAllSimple().stream().map(BaseOptionDO::getCode).toList());
        }


        // -------------------------------------------------------------------------------------------------------------


        // 板块/指数
        else if (stockTypeEnum == StockTypeEnum.TDX_BLOCK) {

            codes = baseBlockService.listAllSimple().stream()
                                    // .filter(e -> Objects.equals(stockTypeEnum.getType(), e.getType()))
                                    .map(BaseBlockDO::getCode)
                                    .toList();

        }

        // 个股/ETF/港股/美股
        else if (StockTypeEnum.isStock(stockTypeEnum)) {

            codes = baseStockService.listAllSimple().stream()
                                    .filter(e -> Objects.equals(stockTypeEnum.getType(), e.getType()))
                                    .map(BaseStockDO::getCode)
                                    .toList();
        }

        // 期权标的
        else if (StockTypeEnum.isOptionUnderlying(stockTypeEnum)) {
            codes = baseOptionUnderlyingService.listAllSimple().stream().map(BaseOptionUnderlyingDO::getCode).toList();
        }

        // 期权
        else if (StockTypeEnum.isOption(stockTypeEnum)) {
            codes = baseOptionService.listAllSimple().stream().map(BaseOptionDO::getCode).toList();
        }


        // -------------------------------------------------------------------------------------------------------------


        // 27s / 1.6s / 3.7s
        // return ParallelCalcUtil.map(codes, this::get_market_snapshot, ThreadPoolType.IO_INTENSIVE);

        // 27s / 1.6s / 3.7s
        List<StockSnapshotKlineDTO> list = codes.parallelStream().map(code -> {
                                                    try {
                                                        return get_market_snapshot(code);
                                                    } catch (Exception ex) {
                                                        log.error("get_market_snapshot - err     >>>     stockTypeEnum : [{}] , code : [{}]", stockTypeEnum, code, ex);
                                                        return null;
                                                    }
                                                })
                                                .filter(Objects::nonNull)
                                                .toList();


        log.info("getAll - end     >>>     stockTypeEnum : {} , size : {} , time : {}", stockTypeEnum, list.size(), DateTimeUtil.formatNow2Hms(start));
        return list;
    }


    public List<StockSnapshotKlineDTO> getBatch_2(List<String> codes) {


        List<String> formatCodes = TdxFormatCodeUtil.formatCodes(codes);


        // 批量获取快照数据get_market_snapshot_batch
        //
        // https://help.tdx.com.cn/quant/docs/markdown/mindoc-1ctuhthaq5qmg/mindoc-1hlnpjm512efk.html


        // 参数          是否必选     参数类型          参数说明
        // stock_list     Y	      list[str]     证券代码列表，须带市场后缀，例如 ["600000.SH", "688318.SH"]
        // field_list     N	      list[str]     指定返回字段，为空 [] 返回全部字段，未知字段静默忽略
        // return_df      N	      bool	        为 True 且已安装 pandas 时返回 DataFrame（行索引为证券代码），否则返回 dict


        JSONObject result = call("get_market_snapshot_batch",

                                 Map.of("stock_code", formatCodes,
                                        "field_list", SNAPSHOT_FIELDS,
                                        "return_df", false));


        // {
        //   "600000.SH": {
        //   "Amount": "46996.94",
        //   "Average": "9.08",
        //   "Before5MinNow": "9.09",
        //   "Buyp": ["9.07", "9.06", "9.05", "9.04", "9.03"],
        //   "Buyv": ["4467", "11048", "7788", "5161", "4586"],
        //   "DownHome": "0",
        //   "InOutFlag": "2",
        //   "Inside": "247892",
        //   "ItemNum": "3716",
        //   "Jjjz": "3330583.75",
        //   "LastClose": "9.06",
        //   "Max": "9.15",
        //   "Min": "9.00",
        //   "Now": "9.07",
        //   "NowVol": "53978",
        //   "Open": "9.05",
        //   "Outside": "269701",
        //   "RefreshTime": "153058",
        //   "Sellp": ["9.08", "9.09", "9.10", "9.11", "9.12"],
        //   "Sellv": ["2564", "1316", "2574", "5680", "6306"],
        //   "TickDiff": "0.00",
        //   "UpHome": "0",
        //   "Volume": "517592",
        //   "XsFlag": "2",
        //   "ZAFPre3": "1.01",
        //   "Zangsu": "-0.22"
        //   }
        // }


        LocalDateTime now = LocalDateTime.now();


        List<StockSnapshotKlineDTO> quotes = result.entrySet()
                                                   .stream()
                                                   .map(entry -> {

                                                       String code = entry.getKey();
                                                       JSONObject data = (JSONObject) entry.getValue();

                                                       return new TdxRealtimeQuoteDTO(
                                                               code,
                                                               NumUtil.of(data.getDouble("Open")),
                                                               NumUtil.of(data.getDouble("Max")),
                                                               NumUtil.of(data.getDouble("Min")),
                                                               NumUtil.of(data.getDouble("Now")),
                                                               result.getLongValue("Volume", 0L),
                                                               NumUtil.of(data.getDouble("Amount")),
                                                               NumUtil.of(data.getDouble("LastClose"))
                                                               // now.toLocalDate().atTime(DateTimeUtil.parseTime__HH_mm_ss(data.getString("RefreshTime")))

                                                       ).toStockSnapshotKlineDTO();
                                                   })
                                                   .toList();


        return quotes;
    }


}