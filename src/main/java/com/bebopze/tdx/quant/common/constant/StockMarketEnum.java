package com.bebopze.tdx.quant.common.constant;

import com.bebopze.tdx.quant.common.constant.tq.TdxTqMarketEnum;
import com.google.common.collect.Lists;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;
import java.util.Objects;
import java.util.Set;


/**
 * A股 - 交易所                          支持   A股code / ETF code   匹配
 *
 * @author: bebopze
 * @date: 2025/5/9
 *
 *         -
 * @see TdxTqMarketEnum
 */
@AllArgsConstructor
public enum StockMarketEnum {


    // ------------------- A股


    // 个股 - 00xxxx
    // 个股 - 30xxxx

    // ETF - 1xxxxx
    SZ("深交所", 0, "sz", "SA", "SZ", "SZ", Set.of("0", "3", "1")),


    // 个股 - 60xxxx
    // 个股 - 68xxxx

    // ETF - 5xxxxx

    // 板块 - 88xxxx
    SH("上交所", 1, "sh", "HA", "SH", "SH", Set.of("6", "5", "8")),


    // 个股 - 92xxxx
    BJ("北交所", 2, "bj", "B", "BJ", "BJ", Set.of("9")),


    // ------------------- 港股


    // 00   01   02   03   04   05   06   07   09
    // 8
    HK_ZB("香港主板", 31, "31", "", "HK", "HK", Set.of("00", "01", "02", "03", "04", "05", "06", "07", "09", "8")),


    // 08
    HK_CYB("香港创业板", 48, "48", "", "HK", "HK", Set.of("08")),


    // ------------------- 美股


    US("美股", 74, "74", "", "US", "US", Set.of()),


    // ------------------- 中金所期货


    CFF("中金所期货", 47, "47", "", "", "CFF", Set.of("IM", "IF", "IH")),


    // ------------------- 期权


    CFFO("中金所期权", 7, "7", "", "", "CFFO", Set.of("MO", "IO", "HO")),


    SHO("上交所期权", 8, "sh", "HA", "SH", "SHO", Set.of("1")),
    SZO("深交所期权", 9, "sz", "SA", "SZ", "SZO", Set.of("9")),


    ;


    /**
     * A股 交易所（深交所、上交所、北交所）
     */
    @Getter
    private String marketDesc;

    /**
     * 通达信 - 交易所 类型（0-深圳；1-上海；2-北京；）
     */
    @Getter
    private Integer tdxMarketType;

    /**
     * 通达信 - 交易所 code
     */
    @Getter
    private String tdxMarketTypeSymbol;


    /**
     * 东方财富 - 交易所 类型
     */
    @Getter
    private String eastMoneyMarket;
    /**
     * 雪球 - 交易所 类型
     */
    @Getter
    private String xueqiuMarket;
    /**
     * 通达信TQ - 交易所 类型
     */
    @Getter
    private String tdxTqMarket;


    /**
     * A股 - 股票代码 前缀（前2位）
     */
    @Getter
    private Set<String> stockCodePrefixSet;


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * A股 + ETF + TDX_BLOCK
     */
    private static final List<StockMarketEnum> A_ETF_TDX_BLOCK__enums = Lists.newArrayList(SZ, SH, BJ);
    /**
     * 港股
     */
    private static final List<StockMarketEnum> HK_enums = Lists.newArrayList(HK_ZB, HK_CYB);
    /**
     * 期权
     */
    private static final List<StockMarketEnum> OPTION_enums = Lists.newArrayList(SHO, SZO);


    // -----------------------------------------------------------------------------------------------------------------


    public static StockMarketEnum getByStockCode(String stockCode) {


        StockTypeEnum stockTypeEnum = StockTypeEnum.getByStockCode(stockCode);


        // ---------- A股/ETF


        if (StockTypeEnum.isAStock_ETF_block(stockTypeEnum)) {
            // A股（前1位）
            String codePrefix = stockCode.trim().substring(0, 1);

            for (StockMarketEnum value : A_ETF_TDX_BLOCK__enums) {
                if (value.stockCodePrefixSet.contains(codePrefix)) {
                    return value;
                }
            }
        }


        // ---------- 港美股


        // 港股
        if (Objects.equals(stockTypeEnum, StockTypeEnum.HK_STOCK)) {
            // 港股（前2位）
            String codePrefix_2 = stockCode.trim().substring(0, 2);
            String codePrefix_1 = stockCode.trim().substring(0, 1);

            for (StockMarketEnum value : HK_enums) {
                if (value.stockCodePrefixSet.contains(codePrefix_2) || value.stockCodePrefixSet.contains(codePrefix_1)) {
                    return value;
                }
            }
        }


        // 美股
        if (Objects.equals(stockTypeEnum, StockTypeEnum.US_STOCK)) {
            return US;
        }


        // ---------- 中金所期货

        if (Objects.equals(stockTypeEnum, StockTypeEnum.SIF_OPTION_UNDERLYING)) {
            // 期权（前2位）
            String codePrefix = stockCode.trim().substring(0, 2);

            for (StockMarketEnum value : StockMarketEnum.values()) {
                if (value.stockCodePrefixSet.contains(codePrefix)) {
                    return value;
                }
            }
        }


        // ---------- ETF期权

        if (Objects.equals(stockTypeEnum, StockTypeEnum.ETF_OPTION)) {
            // 期权（前1位）
            String codePrefix = stockCode.trim().substring(0, 1);

            for (StockMarketEnum value : OPTION_enums) {
                if (value.stockCodePrefixSet.contains(codePrefix)) {
                    return value;
                }
            }
        }


        // ---------- 股指期权

        if (Objects.equals(stockTypeEnum, StockTypeEnum.SIF_OPTION)) {
            // 期权（前2位）
            String codePrefix = stockCode.trim().substring(0, 2);

            for (StockMarketEnum value : StockMarketEnum.values()) {
                if (value.stockCodePrefixSet.contains(codePrefix)) {
                    return value;
                }
            }
        }


        return null;
    }

    public static StockMarketEnum getByTdxMarketType(Integer tdxMarketType) {
        for (StockMarketEnum value : StockMarketEnum.values()) {
            if (value.tdxMarketType.equals(tdxMarketType)) {
                return value;
            }
        }
        return null;
    }


    /**
     * stockCode  ->  东财 market
     *
     * @param stockCode
     * @return
     */
    public static String getEastMoneyMarketByStockCode(String stockCode) {
        StockMarketEnum stockMarketEnum = getByStockCode(stockCode);
        return stockMarketEnum == null ? null : stockMarketEnum.eastMoneyMarket;
    }


    public static String getMarketSymbol(String stockCode) {
        StockMarketEnum stockMarketEnum = getByStockCode(stockCode);
        return stockMarketEnum == null ? null : stockMarketEnum.tdxMarketTypeSymbol;
    }


    public static String getXueqiuMarket(String stockCode) {
        StockMarketEnum stockMarketEnum = getByStockCode(stockCode);
        return stockMarketEnum == null ? null : stockMarketEnum.xueqiuMarket;
    }

    public static String getTdxTqMarket(String stockCode) {
        StockMarketEnum stockMarketEnum = getByStockCode(stockCode);
        return stockMarketEnum == null ? null : stockMarketEnum.tdxTqMarket;
    }

    public static String getMarketSymbol(Integer tdxMarketType) {
        StockMarketEnum stockMarketEnum = getByTdxMarketType(tdxMarketType);
        return stockMarketEnum == null ? null : stockMarketEnum.tdxMarketTypeSymbol;
    }


    public static Integer getTdxMarketType(String stockCode) {
        StockMarketEnum stockMarketEnum = getByStockCode(stockCode);
        return stockMarketEnum == null ? null : stockMarketEnum.tdxMarketType;
    }


    /**
     * 是否 北交所
     *
     * @param stockCode
     * @return
     */
    public static boolean isBJ(String stockCode) {
        return Objects.equals(StockMarketEnum.getByStockCode(stockCode), StockMarketEnum.BJ);
    }


}