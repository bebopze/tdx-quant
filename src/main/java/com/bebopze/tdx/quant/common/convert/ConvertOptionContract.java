package com.bebopze.tdx.quant.common.convert;

import com.bebopze.tdx.quant.common.domain.dto.option.OptionDailyBarDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionNewContractDTO;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * 期权合约要素 - 推导
 *
 * <p>
 * 日更需要把「base_option 里没有的新合约」补录进来，元数据优先级：
 * <ol>
 *     <li>{@code /v1/newlist} 当日新上市名单（上市日/到期日/行权价/合约单位/标的 最权威）；</li>
 *     <li>取数代码（中金所 IO/HO/MO：品种+年月+C/P+行权价，可完整解析）；</li>
 *     <li>日线 CSV 的「期权简称」+ 行权价（沪深 ETF 期权：如「300ETF购3月5500」）。</li>
 * </ol>
 * 到期日兜底：ETF 期权 = 合约月份第 4 个星期三；中金所股指期权 = 合约月份第 3 个星期五。
 * 解析不出关键要素（标的/行权价/到期日）时返回 null，宁可不入库也不写脏数据。
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Slf4j
public class ConvertOptionContract {


    /**
     * 中金所股指期权 品种 -> [标的代码, 标的名称, 合约乘数]
     */
    private static final Map<String, String[]> CFFEX_UNDERLYING = Map.of(
            "IO", new String[]{"IF300", "沪深300", "100"},
            "HO", new String[]{"IH50", "上证50", "100"},
            "MO", new String[]{"IM1000", "中证1000", "100"}
    );

    /**
     * 中金所期权代码：IO2612-C-3500 / HO2706-P-2400
     */
    private static final Pattern CFFEX_CODE = Pattern.compile("^([A-Za-z]{2})(\\d{2})(\\d{2})-([CcPp])-(\\d+(?:\\.\\d+)?)$");

    /**
     * 沪深 ETF 期权简称：300ETF购3月5500 / 50ETF沽12月2800 / 沪深300ETF购5月3700A
     */
    private static final Pattern ETF_NAME = Pattern.compile("^(.+?)(购|沽)(\\d{1,2})月(.*)$");


    /**
     * 推导合约要素
     *
     * @param code       取数代码
     * @param exchange   交易所（上交所 / 深交所 / 中金所）
     * @param meta       newlist 元数据（可为 null）
     * @param bars       日线（用于简称/行权价兜底，不能为空）
     * @param nameToCode 标的名称 -> 标的代码（取自 base_option）
     */
    public static ResolvedContract resolve(String code,
                                           String exchange,
                                           OptionNewContractDTO meta,
                                           List<OptionDailyBarDTO> bars,
                                           Map<String, String> nameToCode) {

        if (StringUtils.isBlank(code) || bars == null || bars.isEmpty()) {
            return null;
        }

        Integer tdxMarketType = switch (StringUtils.defaultString(exchange)) {
            case "上交所" -> 8;
            case "深交所" -> 9;
            case "中金所" -> 7;
            default -> null;
        };
        if (tdxMarketType == null) {
            return null;
        }

        LocalDate firstBarDate = bars.get(0).getDate();
        String barName = firstNonBlankName(bars);
        BigDecimal barStrike = firstNonNullStrike(bars);

        ResolvedContract r = new ResolvedContract();
        r.setCode(code);
        r.setTdxMarketType(tdxMarketType);
        r.setStartDate(meta != null && meta.getListDate() != null ? meta.getListDate() : firstBarDate);


        if (tdxMarketType == 7) {
            if (!resolveCffex(r, code, meta, barName, barStrike)) {
                return null;
            }
        } else {
            if (!resolveEtf(r, exchange, meta, barName, barStrike, firstBarDate, nameToCode)) {
                return null;
            }
        }

        // 兜底：名称/代码
        if (StringUtils.isBlank(r.getName())) {
            r.setName(StringUtils.defaultIfBlank(barName, code));
        }
        if (StringUtils.isBlank(r.getSymbol())) {
            r.setSymbol(meta != null ? meta.getContractCode() : null);
        }

        // 关键字段校验（base_option 均为 NOT NULL）
        if (r.getCallPutType() == null || r.getStrikePrice() == null || r.getMultiplier() == null
                || r.getUnderlyingCode() == null || r.getEndDate() == null || r.getStartDate() == null
                || r.getContractMonth() == null) {
            log.warn("期权合约要素推导失败（跳过入库） code={} exchange={} meta={}", code, exchange, meta != null);
            return null;
        }

        return r;
    }


    // -----------------------------------------------------------------------------------------------------------------


    private static boolean resolveCffex(ResolvedContract r, String code, OptionNewContractDTO meta,
                                        String barName, BigDecimal barStrike) {

        Matcher m = CFFEX_CODE.matcher(code);
        String[] underlying = null;
        BigDecimal codeStrike = null;
        String codeCallPut = null;
        Integer contractMonth = null;

        if (m.matches()) {
            underlying = CFFEX_UNDERLYING.get(m.group(1).toUpperCase());
            // 26 + 12 -> 202612（年份补 20）
            String ym = "20" + m.group(2) + m.group(3);
            contractMonth = Integer.valueOf(ym);
            codeCallPut = "C".equalsIgnoreCase(m.group(4)) ? "C" : "P";
            try {
                codeStrike = new BigDecimal(m.group(5));
            } catch (NumberFormatException ignore) {
                // 忽略
            }
        }

        // 标的（代码解析优先；newlist 兜底）
        if (underlying != null) {
            r.setUnderlyingCode(underlying[0]);
            r.setUnderlyingName(underlying[1]);
        } else if (meta != null) {
            r.setUnderlyingCode(meta.getUnderlyingCode());
            r.setUnderlyingName(meta.getUnderlyingName());
        }

        // 行权价 / 认购认沽 / 合约月份
        r.setStrikePrice(meta != null && meta.getStrike() != null ? meta.getStrike() : (codeStrike != null ? codeStrike : barStrike));
        r.setCallPutType(meta != null && meta.callPutType() != null ? meta.callPutType() : codeCallPut);

        if (meta != null && meta.getExpiryDate() != null) {
            r.setEndDate(meta.getExpiryDate());
            r.setContractMonth(meta.getExpiryDate().getYear() * 100 + meta.getExpiryDate().getMonthValue());
        } else if (contractMonth != null) {
            r.setContractMonth(contractMonth);
            r.setEndDate(thirdFriday(contractMonth));
        }

        r.setMultiplier(meta != null && meta.getContractUnit() != null ? meta.getContractUnit() : 100);
        r.setUnderlyingType(2);
        r.setName(meta != null && StringUtils.isNotBlank(meta.getShortName()) ? meta.getShortName() : barName);
        r.setSymbol(meta != null && StringUtils.isNotBlank(meta.getContractCode()) ? meta.getContractCode() : code);

        return r.getUnderlyingCode() != null;
    }


    private static boolean resolveEtf(ResolvedContract r, String exchange, OptionNewContractDTO meta,
                                      String barName, BigDecimal barStrike, LocalDate firstBarDate,
                                      Map<String, String> nameToCode) {

        String underlyingName = meta != null ? meta.getUnderlyingName() : null;
        String underlyingCode = meta != null ? meta.getUnderlyingCode() : null;
        String callPut = meta != null ? meta.callPutType() : null;
        BigDecimal strike = meta != null ? meta.getStrike() : null;
        LocalDate expiry = meta != null ? meta.getExpiryDate() : null;
        Integer month = null;

        Matcher m = StringUtils.isNotBlank(barName) ? ETF_NAME.matcher(barName.trim()) : null;
        if (m != null && m.matches()) {
            if (StringUtils.isBlank(underlyingName)) {
                underlyingName = m.group(1).trim();
            }
            if (callPut == null) {
                callPut = "购".equals(m.group(2)) ? "C" : "P";
            }
            month = Integer.valueOf(m.group(3));
        }

        if (strike == null) {
            strike = barStrike;
        }
        if (StringUtils.isBlank(underlyingCode) && StringUtils.isNotBlank(underlyingName) && nameToCode != null) {
            underlyingCode = nameToCode.get(underlyingName);
        }

        // 合约月份 / 到期日
        Integer contractMonth = null;
        if (expiry != null) {
            contractMonth = expiry.getYear() * 100 + expiry.getMonthValue();
        } else if (month != null && month >= 1 && month <= 12) {
            // 以首根K线日期推断年份：该月第4个星期三已过 -> 顺延到下一年
            int year = firstBarDate.getYear();
            contractMonth = year * 100 + month;
            expiry = ConvertOptionTQuote.fourthWednesday(contractMonth);
            if (expiry.isBefore(firstBarDate)) {
                contractMonth = (year + 1) * 100 + month;
                expiry = ConvertOptionTQuote.fourthWednesday(contractMonth);
            }
        }

        r.setUnderlyingCode(underlyingCode);
        r.setUnderlyingName(underlyingName);
        r.setCallPutType(callPut);
        r.setStrikePrice(strike);
        r.setContractMonth(contractMonth);
        r.setEndDate(expiry);
        r.setMultiplier(meta != null && meta.getContractUnit() != null ? meta.getContractUnit() : 10000);
        r.setUnderlyingType(1);
        r.setName(meta != null && StringUtils.isNotBlank(meta.getShortName()) ? meta.getShortName() : barName);
        r.setSymbol(meta != null ? meta.getContractCode() : null);

        return true;
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 合约月份第 3 个星期五（中金所股指期权标准到期日）
     */
    public static LocalDate thirdFriday(int contractMonth) {
        int year = contractMonth / 100;
        int month = contractMonth % 100;
        if (year < 1990 || month < 1 || month > 12) {
            return null;
        }
        YearMonth ym = YearMonth.of(year, month);
        LocalDate first = ym.atDay(1);
        int offset = Math.floorMod(DayOfWeek.FRIDAY.getValue() - first.getDayOfWeek().getValue(), 7);
        return first.plusDays(offset + 14L);
    }


    private static String firstNonBlankName(List<OptionDailyBarDTO> bars) {
        for (OptionDailyBarDTO bar : bars) {
            if (bar != null && StringUtils.isNotBlank(bar.getName())) {
                return bar.getName().trim();
            }
        }
        return null;
    }

    private static BigDecimal firstNonNullStrike(List<OptionDailyBarDTO> bars) {
        for (OptionDailyBarDTO bar : bars) {
            if (bar != null && bar.getStrike() != null && bar.getStrike().signum() > 0) {
                return bar.getStrike();
            }
        }
        return null;
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Data
    public static class ResolvedContract {

        private String code;

        /**
         * 合约名称（交易所简称）
         */
        private String name;

        /**
         * 数据商原始代码（仅作展示，业务不读取）
         */
        private String symbol;

        /**
         * C / P
         */
        private String callPutType;

        private BigDecimal strikePrice;

        private Integer multiplier;

        /**
         * 1-ETF；2-指数
         */
        private Integer underlyingType;

        private String underlyingCode;

        private String underlyingName;

        /**
         * yyyyMM
         */
        private Integer contractMonth;

        private LocalDate startDate;

        private LocalDate endDate;

        /**
         * 7-中金所；8-上交所；9-深交所
         */
        private Integer tdxMarketType;
    }
}
