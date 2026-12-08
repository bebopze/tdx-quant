package com.bebopze.tdx.quant.common.domain.trade.resp;

import com.bebopze.tdx.quant.common.util.NumUtil;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;


/**
 * 实时行情：买5 / 卖5
 *
 * @author: bebopze
 * @date: 2025/5/11
 */
@Data
public class SHSZQuoteSnapshotResp implements Serializable {


    //   {
    //       code: "300059",
    //       name: "东方财富",
    //       sname: "东方财富",
    //       flag: 0,
    //       transMarket: 0,
    //       transType: 80,
    //       topprice: "25.46",
    //       bottomprice: "16.98",
    //       nt: "25.00",
    //       nb: "16.66",
    //       status: 0,
    //       tradeperiod: 11,
    //       fivequote: {
    //            yesClosePrice: "21.22",
    //            yesSettlePrice: "0.00",
    //            yesClosePriceE: null,
    //            openPrice: "21.21",
    //            sale1: "20.83",
    //            sale2: "20.84",
    //            sale3: "20.85",
    //            sale4: "20.86",
    //            sale5: "20.87",
    //            buy1: "20.82",
    //            buy2: "20.81",
    //            buy3: "20.80",
    //            buy4: "20.79",
    //            buy5: "20.78",
    //            sale1_count: 7368,
    //            sale2_count: 4125,
    //            sale3_count: 4639,
    //            sale4_count: 3051,
    //            sale5_count: 3036,
    //            buy1_count: 7529,
    //            buy2_count: 9263,
    //            buy3_count: 18581,
    //            buy4_count: 3306,
    //            buy5_count: 5282
    //       },
    //       realtimequote: {
    //            open: "21.21",
    //            high: "21.27",
    //            low: "20.77",
    //            avg: "20.91",
    //            zd: "-0.39",
    //            zdf: "-1.84%",
    //            turnover: "1.65%",
    //            currentPrice: "20.83",
    //            settlePrice: "209.07",
    //            volume: "2203757",
    //            amount: "4607385600",
    //            wp: "875529",
    //            np: "1328228",
    //            time: "15:34:39",
    //            date: "20250509",
    //            openE: null,
    //            highE: null,
    //            lowE: null,
    //            zdE: null,
    //            currentPriceE: null
    //       },
    //       pricelimit: {
    //            upper: "21.25",
    //            lower: "20.41"
    //       }
    //   }


    // -------------------------------------------


    //       code: "300059",
    //       name: "东方财富",
    //       sname: "东方财富",
    //
    //       flag: 0,
    //       transMarket: 0,
    //       transType: 80,
    //
    //       topprice: "25.46",
    //       bottomprice: "16.98",
    //       nt: "25.00",
    //       nb: "16.66",
    //
    //       status: 0,
    //       tradeperiod: 11,


    // 证券代码
    private String code;
    // 证券名称
    private String name;
    // 简称？
    private String sname;


    // -
    private String flag;
    private String transMarket;
    private String transType;


    // 涨停价（昨日收盘价 计算 - 今日有效）
    private double topprice;
    // 跌停价（昨日收盘价 计算 - 今日有效）
    private double bottomprice;

    // 预估-涨停价（今日收盘价 计算 - 明日有效）
    private double nt;
    // 预估-跌停价（今日收盘价 计算 - 明日有效）
    private double nb;


    // -
    private String status;
    private String tradeperiod;


    // ------------------------------------------- 买5 / 卖5
    private FivequoteDTO fivequote;


    //       fivequote: {
    //            yesClosePrice: "21.22",
    //            yesSettlePrice: "0.00",
    //            yesClosePriceE: null,
    //            openPrice: "21.21",
    //            sale1: "20.83",
    //            sale2: "20.84",
    //            sale3: "20.85",
    //            sale4: "20.86",
    //            sale5: "20.87",
    //            buy1: "20.82",
    //            buy2: "20.81",
    //            buy3: "20.80",
    //            buy4: "20.79",
    //            buy5: "20.78",
    //            sale1_count: 7368,
    //            sale2_count: 4125,
    //            sale3_count: 4639,
    //            sale4_count: 3051,
    //            sale5_count: 3036,
    //            buy1_count: 7529,
    //            buy2_count: 9263,
    //            buy3_count: 18581,
    //            buy4_count: 3306,
    //            buy5_count: 5282
    //       },


    /**
     * `买5 / 卖5
     */
    @Data
    public static class FivequoteDTO implements Serializable {


        // 昨日-收盘价
        private double yesClosePrice;
        // -
        private double yesSettlePrice;
        // -
        private double yesClosePriceE;
        // 今日-开盘价
        private double openPrice;


        // 卖1->卖5       小 -> 大

        // 11
        private double sale1;
        private double sale2;
        private double sale3;
        private double sale4;
        // 15（报价最高）
        private double sale5;   // 一键买入


        // 买1->买5       大 -> 小

        // 15
        private double buy1;
        private double buy2;
        private double buy3;
        private double buy4;
        // 11（出价最低）
        private double buy5;   // 一键卖出


        // S量
        private Integer sale1_count;
        private Integer sale2_count;
        private Integer sale3_count;
        private Integer sale4_count;
        private Integer sale5_count;

        // B量
        private Integer buy1_count;
        private Integer buy2_count;
        private Integer buy3_count;
        private Integer buy4_count;
        private Integer buy5_count;


        // ----------------------------------- 盘前 买5/卖5 = 0（用 yesClosePrice 代替）


        public double getSale1() {
            return defaultVal(sale1);
        }

        public double getBuy1() {
            return defaultVal(buy1);
        }


        public double defaultVal(double sourceVal) {
            return sourceVal == 0 ? yesClosePrice : sourceVal;
        }
    }


    // ------------------------------------------- 实时报价
    private RealtimequoteDTO realtimequote;


    //       realtimequote: {
    //            open: "21.21",
    //            high: "21.27",
    //            low: "20.77",
    //            avg: "20.91",
    //            zd: "-0.39",
    //            zdf: "-1.84%",
    //            turnover: "1.65%",
    //            currentPrice: "20.83",
    //            settlePrice: "209.07",
    //            volume: "2203757",
    //            amount: "4607385600",
    //            wp: "875529",
    //            np: "1328228",
    //            time: "15:34:39",
    //            date: "20250509",
    //
    //            openE: null,
    //            highE: null,
    //            lowE: null,
    //            zdE: null,
    //            currentPriceE: null
    //       },


    /**
     * 实时报价
     */
    @Data
    public static class RealtimequoteDTO implements Serializable {


        private double open;
        private double high;
        private double low;
        // 均价
        private double avg;


        // 涨跌额（-0.39）
        private double zd;
        // 涨跌幅（-1.84%）
        private String zdf;
        // 换手率（1.65%）
        private String turnover;


        // 当前价格（实时）
        private double currentPrice;


        //
        private double settlePrice;


        // 成交量（2203757）
        private Long volume;
        // 成交额（4607385600 - 46亿）
        private double amount;


        // 875529
        private String wp;
        // 1328228
        private String np;


        // 时间（15:34:39）
        private String time;
        // 日期（20250509）
        private String date;


        // ----- 自定义 字段
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        private LocalDateTime dateTime;


        // --------------------------- 已废弃（全 null）
        private String openE;
        private String highE;
        private String lowE;
        private String zdE;
        private String currentPriceE;


        // ---------------------------------------- 自定义字段（pct）


        // 昨日-收盘价
        private double prevClose;


        // 涨跌额
        private double openZd;
        private double highZd;
        private double lowZd;
        private double closeZd;


        // 涨跌幅（%）
        private double openPct;
        private double highPct;
        private double lowPct;
        private double closePct;


        public double getPrevClose() {
            if (Double.isNaN(prevClose) || prevClose == 0) {
                prevClose = currentPrice - zd;
            }
            return prevClose;
        }

        public double getOpenZd() {
            return NumUtil.of(open - getPrevClose());
        }

        public double getHighZd() {
            return NumUtil.of(high - getPrevClose());
        }

        public double getLowZd() {
            return NumUtil.of(low - getPrevClose());
        }

        public double getCloseZd() {
            return NumUtil.of(currentPrice - getPrevClose());
        }


        public double getOpenPct() {
            return NumUtil.of(open / getPrevClose() * 100 - 100);
        }

        public double getHighPct() {
            return NumUtil.of(high / getPrevClose() * 100 - 100);
        }

        public double getLowPct() {
            return NumUtil.of(low / getPrevClose() * 100 - 100);
        }

        public double getClosePct() {
            return NumUtil.of(currentPrice / getPrevClose() * 100 - 100);
        }


        // ---------------------------------------- convert


        public Long getVolume() {
            return volume * 100;
        }

        public double getZdf() {
            // -1.84%   ->   -1.84
            return Double.parseDouble(zdf.split("%")[0]);
        }

        public double getTurnover() {
            // 1.65%   ->   1.65
            return Double.parseDouble(turnover.split("%")[0]);
        }


        /**
         * 振幅     =     H/L   x100-100
         *
         * @return
         */
        public double getRangePct() {
            // 振幅       (H/L - 1) x 100%
            return NumUtil.of(low == 0 ? 0 : (high / low - 1) * 100);
        }


        public LocalDate getDate() {
            return getDateTime().toLocalDate();
        }

        public LocalDateTime getDateTime() {
            LocalDate _date = LocalDate.parse(date, DateTimeFormatter.BASIC_ISO_DATE);
            LocalTime _time = LocalTime.parse(time);

            LocalDateTime dateTime = LocalDateTime.of(_date, _time);
            return dateTime;
        }
    }


    // ------------------------------------------- 价格笼子（挂单价不能超过2%）
    private PricelimitDTO pricelimit;

    //   pricelimit: {
    //       upper: 21.25,
    //       lower: 20.41
    //   }


    @Data
    public static class PricelimitDTO implements Serializable {

        // 价格上限   （ C x 1.02 ）
        private double upper;
        // 价格下限   （ C x 0.98 ）
        private double lower;
    }


}