package com.bebopze.tdx.quant.client;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.bebopze.tdx.quant.common.config.BizException;
import com.bebopze.tdx.quant.common.constant.StockTypeEnum;
import com.bebopze.tdx.quant.common.constant.tq.DividendTypeEnum;
import com.bebopze.tdx.quant.common.constant.tq.GetStockListEnum;
import com.bebopze.tdx.quant.common.constant.tq.PeriodEnum;
import com.bebopze.tdx.quant.common.domain.dto.kline.KlineDTO;
import com.bebopze.tdx.quant.common.domain.dto.trade.StockSnapshotKlineDTO;
import com.bebopze.tdx.quant.common.domain.tq.GetGbInfoDTO;
import com.bebopze.tdx.quant.common.domain.tq.GetStockInfoDTO;
import com.bebopze.tdx.quant.common.domain.tq.SimpleStockDTO;
import com.bebopze.tdx.quant.common.util.DateTimeUtil;
import com.bebopze.tdx.quant.common.util.NumUtil;
import com.bebopze.tdx.quant.common.util.TdxFormatCodeUtil;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.util.Assert;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.bebopze.tdx.quant.parser.tdxdata.LdayParser.KLINE_START_DATE;


/**
 * 通达信 TQ API
 *
 * @author: bebopze
 * @date: 2026/10/01
 */
@Slf4j
public class TdxTqAPI {


    /**
     * 检查 通达信 TQ 服务 是否正常
     */
    public static void checkTqServiceHealth() {


        String code = "880515";
        LocalDate now = LocalDate.now();


        try {

            List<KlineDTO> tq_klineDTOList = TdxTqAPI.get_market_data(code,
                                                                      PeriodEnum.DAY,
                                                                      now.minusYears(1),
                                                                      now,
                                                                      DividendTypeEnum.FRONT);


        } catch (Exception e) {

            throw new BizException("通达信 TQ 服务异常     >>>     " + e.getMessage());
        }
    }


    // -------------------------------------------- 分类/板块成份股 ------------------------------------------------------


    /**
     * 获取 市场分类 成份股
     *
     * @param marketEnum 指定代码（5-全部A股；10-所有板块指数；35-所有沪深基金；102-港股；103-美股；）
     */
    public static List<SimpleStockDTO> get_stock_list(GetStockListEnum marketEnum) {


        // 获取系统分类成份股 get_stock_list
        //
        // https://help.tdx.com.cn/quant/docs/markdown/mindoc-1ctuhttn72svo/mindoc-1h10qo3uj48fg.html


        // 参数          是否必选     参数类型        参数说明
        // market         Y         str         指定代码（5-全部A股；10-所有板块指数；35-所有沪深基金；102-港股；103-美股；）
        // list_type      Y         int         返回数据类型（0-只返回代码；1-返回代码和名称；）


        JSONObject result = TdxTqHttpClient.call("get_stock_list",

                                                 Map.of("market", marketEnum.market,
                                                        "list_type", 1));


        String data = result.getString("Value");
        return JSON.parseArray(data, SimpleStockDTO.class);
    }


    /**
     * 获取A股 全部板块 代码列表
     */
    public static List<SimpleStockDTO> get_sector_list() {


        // 获取A股板块代码列表 get_sector_list
        //
        // https://help.tdx.com.cn/quant/docs/markdown/mindoc-1ctuhttn72svo/mindoc-1h10r5907noko.html


        // 参数           是否必选    参数类型    参数说明
        // list_type        Y        int      返回数据类型（0-只返回代码；1-返回代码和名称；）


        JSONObject result = TdxTqHttpClient.call("get_sector_list",

                                                 Map.of("list_type", 1));


        String data = result.getString("Value");
        return JSON.parseArray(data, SimpleStockDTO.class);
    }


    /**
     * 获取 板块 成份股
     *
     * @param block_code 板块 code/name
     * @param block_type 板块类型（block_type=0 表示传入 系统板块   code/name【880952/芯片】）
     *                   -      （block_type=1 表示传入 自定义板块 code/name【YD/月多】）
     */
    public static List<SimpleStockDTO> get_stock_list_in_sector(String block_code, int block_type) {


        // 获取板块成份股 get_stock_list_in_sector
        //
        // https://help.tdx.com.cn/quant/docs/markdown/mindoc-1ctuhttn72svo/mindoc-1h10r92mchgug.html


        //     参数     是否必选    参数类型       参数说明
        // block_code    Y        str         板块代码（block_type=0 表示传入 系统板块  code/name【880952/芯片】）
        // block_type    N        str         板块类型（block_type=1 表示传入 自定义板块 code/name【YD/月多】）
        // list_type     Y        int         返回数据类型（0-只返回代码；1-返回代码和名称；）


        JSONObject result = TdxTqHttpClient.call("get_stock_list_in_sector",

                                                 Map.of("block_code", block_code,
                                                        "block_type", block_type,
                                                        "list_type", 1));


        String data = result.getString("Value");
        return JSON.parseArray(data, SimpleStockDTO.class);
    }


    // -------------------------------------------- 行情类信息 -----------------------------------------------------------

    // https://help.tdx.com.cn/quant/docs/markdown/mindoc-1ctuhthaq5qmg/


    /**
     * 根据股票，获取 历史行情
     *
     * @param stockCode        证券代码（股票/ETF/板块/期权）
     * @param periodEnum       周期（笔/分钟/日/周/月）
     * @param start_time       起始日期
     * @param end_time         结束日期
     * @param dividendTypeEnum 复权类型
     * @return
     */
    public static List<KlineDTO> get_market_data(String stockCode,
                                                 PeriodEnum periodEnum,
                                                 LocalDate start_time,
                                                 LocalDate end_time,
                                                 DividendTypeEnum dividendTypeEnum) {


        // 获取 历史行情     get_market_data
        //
        // https://help.tdx.com.cn/quant/docs/markdown/mindoc-1ctuhthaq5qmg/mindoc-1h10g60jt68sc.html


        // 参数          是否必选     参数类型            参数说明
        // stock_list     Y         List[str]     证券代码列表
        // field_list     N         List[str]     字段筛选，传空则返回全部
        // period         Y         str           周期（笔/分钟/日/周/月）
        // start_time     N         str           起始日期（年月日：yyyyMMdd）
        // end_time       N         str           结束日期（年月日：yyyyMMdd）
        // count          N         int           返回数据个数（每只股票）
        // dividend_type  N         str           复权类型：none不复权、front前复权、back后复权
        // fill_data      N         bool          是否向后填充空缺数据，多只股票一起取k线时使用


        // -------------------------------------------------------------------------------------------------------------


        // code : 688220.SH


        // 通达信 tq API   超级BUG：错误date   +   date重复


        LocalDate startDate = start_time == null ? KLINE_START_DATE : start_time;
        LocalDate endDate = end_time == null ? LocalDate.now() : end_time;


        // -------------------------------------------------------------------------------------------------------------


        JSONObject result = TdxTqHttpClient.call("get_market_data",

                                                 Map.of("stock_list", List.of(TdxFormatCodeUtil.formatCode(stockCode)),
                                                        "field_list", List.of(),
                                                        "period", periodEnum.period,
                                                        "start_time", DateTimeUtil.format_yyyyMMdd(startDate),
                                                        "end_time", DateTimeUtil.format_yyyyMMdd(endDate),
                                                        "count", 0,
                                                        // 默认：前复权
                                                        "dividend_type", dividendTypeEnum == null ? DividendTypeEnum.FRONT.type : dividendTypeEnum.type,
                                                        "fill_data", false));


        List<KlineDTO> dtoList = Lists.newArrayList();


        result.getJSONObject("Value")
              .forEach((code, _data) -> {
                  JSONObject data = (JSONObject) _data;


                  JSONArray date_arr = data.getJSONArray("Date");
                  JSONArray time_arr = data.getJSONArray("Time");

                  JSONArray open_arr = data.getJSONArray("Open");
                  JSONArray high_arr = data.getJSONArray("High");
                  JSONArray low_arr = data.getJSONArray("Low");
                  JSONArray close_arr = data.getJSONArray("Close");

                  JSONArray volume_arr = data.getJSONArray("Volume");
                  JSONArray amount_arr = data.getJSONArray("Amount");


                  if (CollectionUtils.isNotEmpty(close_arr)) {


//                      double prevClose = 0;


                      for (int i = 0; i < close_arr.size(); i++) {
                          KlineDTO dto = new KlineDTO();


                          // -------------------------------------------------------------------------------------------


                          try {
                              // date   ->   59023470（通达信 tq API   超级BUG：错误date   +   date重复）
                              // java.time.format.DateTimeParseException: Text '59023470' could not be parsed: Invalid value for MonthOfYear (valid values 1 - 12): 34
                              // exMsg : date[4526-12-24] 不在 [2017-01-01, 2026-12-02] 范围内
                              dto.setDate(DateTimeUtil.parseDate_yyyyMMdd(date_arr.getString(i)));


                              Assert.isTrue(DateTimeUtil.between(dto.getDate(), startDate, endDate), String.format("date[%s] 不在 [%s, %s] 范围内", dto.getDate(), startDate, endDate));


                          } catch (Exception e) {
                              String date_idx = date_arr.getString(i);
                              log.error("get_market_data - error   =>   日期解析失败 - 跳过     >>>     code : {} , idx : {} , date_idx : {} , exMsg : {}",
                                        code, i, date_idx, e.getMessage());
                              continue;
                          }


                          // -------------------------------------------------------------------------------------------


                          // dto.setDate(DateTimeUtil.parseDate_yyyyMMdd(date_arr.getString(i)));
                          // 分笔/分钟 级别
                          // dto.setTime(DateTimeUtil.parseTime_HHmmss(time_arr.getString(i)));

                          dto.setOpen(open_arr.getDouble(i));
                          dto.setHigh(high_arr.getDouble(i));
                          dto.setLow(low_arr.getDouble(i));
                          dto.setClose(close_arr.getDouble(i));


                          // 股（A股、ETF、美股）
                          long vol = volume_arr.getLong(i);
                          // 手（板块、港股）
                          if (StockTypeEnum.isBlock(code) || StockTypeEnum.isHkStock(code)) {
                              // 股 = 手 x 100
                              vol *= 100;
                          }
                          dto.setVol(vol);


                          // 万元 -> 元
                          dto.setAmo(amount_arr.getDouble(i) * 1_0000);


                          // ------------------------------------------------ 应该 去重+排序后     ->     再计算 涨跌幅


//                          dto.setRangePct(NumUtil.of(dto.getHigh() / dto.getLow() * 100 - 100));
//                          dto.setTurnoverPct(0);
//
//
//                          if (prevClose != 0) {
//                              dto.setChangePrice(NumUtil.of(dto.getClose() - prevClose));
//                              dto.setChangePct(NumUtil.of(dto.getClose() / prevClose * 100 - 100));
//                          }
//
//
//                          prevClose = dto.getClose();


                          // ------------------------------------------------


                          dtoList.add(dto);
                      }
                  }

              });


        // -------------------------------------------------------------------------------------------------------------


        // 去重 + date正序（通达信 tq API   超级BUG：错误date   +   date重复）
        distinct_sortByDate(dtoList, startDate, endDate);


        return dtoList;
    }


    /**
     * 根据股票，获取 实时行情（买5/卖5）
     *
     * @param stock_code 证券代码
     * @return
     */
    public static StockSnapshotKlineDTO get_market_snapshot(String stock_code) {


        // 获取 实时行情     get_market_snapshot
        //
        // https://help.tdx.com.cn/quant/docs/markdown/mindoc-1ctuhthaq5qmg/mindoc-1h10iig4pb6e0.html


        //     参数       是否必选       参数类型                参数说明
        // stock_code       Y            str             证券代码
        // field_list       N          List[str]         字段筛选，传空则返回全部


        JSONObject result = TdxTqHttpClient.call("get_market_snapshot",

                                                 Map.of("stock_code", TdxFormatCodeUtil.formatCode(stock_code),
                                                        "field_list", List.of()));


        // {
        //     'ItemNum': '3342',
        //     'LastClose': '34.21',
        //     'Open': '33.78',
        //     'Max': '36.49',
        //     'Min': '32.50',
        //     'Now': '35.06',
        //     'Volume': '122881',
        //     'NowVol': '1449',
        //     'Amount': '43068.48',
        //     'Inside': '60373',
        //     'Outside': '62509',
        //     'TickDiff': '0.00',
        //     'InOutFlag': '2',
        //     'Jjjz': '0.00',
        //     'Buyp': ['35.05', '35.04', '35.02', '35.01', '35.00'],
        //     'Buyv': ['154', '9', '49', '136', '154'],
        //     'Sellp': ['35.06', '35.07', '35.08', '35.09', '35.10'],
        //     'Sellv': ['4', '31', '139', '4', '4'],
        //     'UpHome': '0',
        //     'DownHome': '0',
        //     'Before5MinNow': '35.15',
        //     'Average': '35.05',
        //     'XsFlag': '2',
        //     'Zangsu': '-0.25',
        //     'ZAFPre3': '-1.83',
        //     'ErrorId': '0'
        // }


        StockSnapshotKlineDTO dto = new StockSnapshotKlineDTO();

        dto.setStockCode(stock_code);
        dto.setStockName(null);

        dto.setDate(KlineAPI.lastTradeDateCache());
        dto.setOpen(NumUtil.of(result.getDouble("Open")));
        dto.setHigh(NumUtil.of(result.getDouble("Max")));
        dto.setLow(NumUtil.of(result.getDouble("Min")));
        dto.setClose(NumUtil.of(result.getDouble("Now")));
        dto.setPrevClose(NumUtil.of(result.getDouble("LastClose")));

        dto.setVol(result.getLongValue("Volume", 0L));
        dto.setAmo(NumUtil.of(result.getDouble("Amount")));


        dto.setRangePct(NumUtil.of(dto.getHigh() / dto.getLow() * 100 - 100));
        dto.setChangePrice(NumUtil.of(dto.getClose() - dto.getPrevClose()));
        dto.setChangePct(NumUtil.of(dto.getClose() / dto.getPrevClose() * 100 - 100));
        dto.setTurnoverPct(Double.NaN);


        return dto;
    }


    /**
     * 获取 证券基本信息
     *
     * @param stock_code 证券代码
     * @return
     */
    public static GetStockInfoDTO get_stock_info(String stock_code) {


        // 获取 证券基本信息   get_stock_info
        //
        // https://help.tdx.com.cn/quant/docs/markdown/mindoc-1ctuhthaq5qmg/mindoc-1h10jj7r7jol4.html


        //     参数       是否必选       参数类型                参数说明
        // stock_code       Y            str             证券代码
        // field_list       N          List[str]         字段筛选，传空则返回全部


        JSONObject result = TdxTqHttpClient.call("get_stock_info",

                                                 Map.of("stock_code", TdxFormatCodeUtil.formatCode(stock_code),
                                                        "field_list", List.of()));


        GetStockInfoDTO dto = JSON.to(GetStockInfoDTO.class, result);
        return dto;
    }


    //


    /**
     * 根据时间段 获取 股本数据     get_gb_info_by_date（每日 股本   ->   计算每日   换手率、流通市值、总市值）
     *
     * @param stock_code 股票代码
     * @param start_date 开始日期
     * @param end_date   截止日期
     */
    public static List<GetGbInfoDTO> get_gb_info_by_date(String stock_code, LocalDate start_date, LocalDate end_date) {


        // 根据时间段 获取 股本数据     get_gb_info_by_date
        //
        // https://help.tdx.com.cn/quant/docs/markdown/mindoc-1ctuhthaq5qmg/mindoc-1hc4303vsv1fk.html


        //       参数       是否必选     参数类型     参数说明
        //   stock_code       Y          str       股票代码
        //   start_date       Y          str       开始日期
        //   end_date         Y          str       截止日期


        // -------------------------------------------------------------------------------------------------------------


        // code : 688220.SH


        // 通达信 tq API   超级BUG_1：错误date   +   date重复
        //
        // 通达信 tq API   超级BUG_2（get_gb_info_by_date）：日期必须使用全部 -> 然后再 手动筛选 日期（直接传入 日期区间   ->   返回 不完整的 错误数据集）


        LocalDate start_date_2 = DateTimeUtil.min(start_date, KLINE_START_DATE);
        LocalDate end_date_2 = LocalDate.now();


        // -------------------------------------------------------------------------------------------------------------


        JSONObject result = TdxTqHttpClient.call("get_gb_info_by_date",

                                                 Map.of("stock_code", TdxFormatCodeUtil.formatCode(stock_code),
                                                        "start_date", DateTimeUtil.format_yyyyMMdd(start_date_2),
                                                        "end_date", DateTimeUtil.format_yyyyMMdd(end_date_2)));


        String data = result.getString("Value");
        List<GetGbInfoDTO> gbInfoDTOList = JSON.parseArray(data, GetGbInfoDTO.class);


        // -------------------------------------------------------------------------------------------------------------


        // 去重 + date正序（通达信 tq API   超级BUG：错误date   +   date重复）
        distinct_sortByDate_2(gbInfoDTOList, start_date, end_date);


        return gbInfoDTOList;
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 去重 + date正序                  // 通达信 tq API   超级BUG：错误date   +   date重复
     *
     * @param dtoList
     */
    private static void distinct_sortByDate(List<KlineDTO> dtoList, LocalDate startDate, LocalDate endDate) {

        // 按日期去重 + 正序（key 冲突时保留后者，即后出现的覆盖先出现的）
        Map<LocalDate, KlineDTO> dateMap = Maps.newTreeMap();


        dtoList.forEach(e -> {
            if (e.getDate() == null || !DateTimeUtil.between(e.getDate(), startDate, endDate)) {
                log.error("date[{}] 不在 [{}, {}] 范围内", e.getDate(), startDate, endDate);
                return;
            }

            dateMap.put(e.getDate(), e);
        });


        dtoList.clear();
        dtoList.addAll(dateMap.values());


        // ------------------------------------------------ 去重+排序后     ->     再计算 涨跌幅


        double prevClose = 0;


        for (KlineDTO dto : dtoList) {

            dto.setRangePct(NumUtil.of(dto.getHigh() / dto.getLow() * 100 - 100));
            dto.setTurnoverPct(0);

            if (prevClose != 0) {
                dto.setChangePrice(NumUtil.of(dto.getClose() - prevClose));
                dto.setChangePct(NumUtil.of(dto.getClose() / prevClose * 100 - 100));
            }


            prevClose = dto.getClose();
        }


    }


    /**
     * 去重 + date正序                  // 通达信 tq API   超级BUG：错误date   +   date重复
     *
     * @param dtoList
     * @param startDate
     * @param endDate
     */
    private static void distinct_sortByDate_2(List<GetGbInfoDTO> dtoList, LocalDate startDate, LocalDate endDate) {

        // 按日期去重 + 正序（key 冲突时保留后者，即后出现的覆盖先出现的）
        Map<LocalDate, GetGbInfoDTO> dateMap = Maps.newTreeMap();


        dtoList.forEach(e -> {
            if (e.getDate() == null || !DateTimeUtil.between(e.getDate(), startDate, endDate)) {
                log.error("date[{}] 不在 [{}, {}] 范围内", e.getDate(), startDate, endDate);
                return;
            }

            dateMap.put(e.getDate(), e);
        });


        dtoList.clear();
        dtoList.addAll(dateMap.values());
    }


    // -----------------------------------------------------------------------------------------------------------------


    public static void main(String[] args) {


        // GetStockInfoDTO stockInfo = get_stock_info("000001.SZ");
        // GetStockInfoDTO stockInfo = get_stock_info("10011565.SHO");
        // GetStockInfoDTO stockInfo = get_stock_info("MO2709-C-7000.CFFO");
        GetStockInfoDTO stockInfo = get_stock_info("MO2701-C-7500");
        System.out.println(stockInfo);


//        System.out.println(get_stock_list(GetStockListEnum.A_STOCK));
//        System.out.println(get_sector_list());
//        System.out.println(get_stock_list_in_sector("880952", 1));
//
//
//        System.out.println(get_market_data("000001.SZ", PeriodEnum.DAY, LocalDate.of(2017, 1, 1), null, DividendTypeEnum.NONE));
//        System.out.println(get_market_snapshot("880003.SH"));
//
//
//        System.out.println(get_gb_info_by_date("000001.SZ", LocalDate.of(2017, 1, 1), null));
//        System.out.println(get_gb_info_by_date("880515.SH", LocalDate.of(2017, 1, 1), null));
//        System.out.println(get_gb_info_by_date("300783.SZ", LocalDate.of(2019, 7, 12), LocalDate.of(2026, 9, 30)));


//        System.out.println(get_market_data("688220", PeriodEnum.DAY, LocalDate.of(2017, 1, 1), null, DividendTypeEnum.NONE));
//        System.out.println(get_gb_info_by_date("688220", LocalDate.of(2017, 1, 1), LocalDate.now()));
//        System.out.println(get_gb_info_by_date("688220", LocalDate.of(2022, 1, 14), LocalDate.now()));
    }


}