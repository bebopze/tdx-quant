package com.bebopze.tdx.quant.common.convert;

import com.bebopze.tdx.quant.common.domain.dto.option.OptionDailyBarDTO;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;


/**
 * 期权日线 - CSV 解析 + base_option.kline_his 合并
 *
 * <p>
 * 输入为行情 API 的 19 列日线 CSV（UTF-8 带 BOM、LF/CRLF、零成交日价格列为空），
 * 输出与 {@code base_option.kline_his} 完全一致的 13 列行：
 * {@code [日期,O,H,L,C,VOL,AMO,振幅,涨跌幅,涨跌额,换手率,流通股本,总股本]}。
 * </p>
 *
 * <p>
 * 口径（与 2026-11-25 全量导入一致）：
 * <ul>
 *     <li>零成交日：O=H=L=C=有效收盘价（收盘价 -> 结算价 -> 前结算价）；</li>
 *     <li>振幅 = (H/L-1)*100；涨跌幅/涨跌额 以「上一根收盘价」为基准；</li>
 *     <li>价格/金额/百分比 统一 5 位小数，空值不写 0（无成交时价格仍有合成值）。</li>
 * </ul>
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Slf4j
public class ConvertOptionDailyCsv {


    public static final int SCALE = 5;


    /**
     * 解析 19 列日线 CSV
     */
    public static List<OptionDailyBarDTO> parse(String csv) {

        List<OptionDailyBarDTO> result = new ArrayList<>();
        if (StringUtils.isBlank(csv)) {
            return result;
        }

        String text = removeBom(csv);
        String[] lines = text.split("\r?\n", -1);
        if (lines.length < 2 || StringUtils.isBlank(lines[0])) {
            return result;
        }

        Map<String, Integer> idx = headerIndex(lines[0]);
        Integer iDate = idx.get("日期");
        if (iDate == null) {
            throw new IllegalArgumentException("期权日线 CSV 缺少[日期]列: " + StringUtils.abbreviate(lines[0], 120));
        }

        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (StringUtils.isBlank(line)) {
                continue;
            }

            String[] arr = line.split(",", -1);
            if (arr.length <= iDate) {
                continue;
            }

            LocalDate date = parseDate(field(arr, iDate));
            if (date == null) {
                continue;
            }

            OptionDailyBarDTO bar = new OptionDailyBarDTO();
            bar.setDate(date);
            bar.setTradeCode(blankToNull(field(arr, idx.get("交易代码"))));
            bar.setStrike(parseDecimal(field(arr, idx.get("行权价"))));
            bar.setName(blankToNull(field(arr, idx.get("期权简称"))));
            bar.setAmount(parseDecimal(field(arr, idx.get("成交额"))));
            bar.setPrevSettlement(parseDecimal(field(arr, idx.get("前结算价"))));
            bar.setOpen(parseDecimal(field(arr, idx.get("开盘价"))));
            bar.setHigh(parseDecimal(field(arr, idx.get("最高价"))));
            bar.setLow(parseDecimal(field(arr, idx.get("最低价"))));
            bar.setClose(parseDecimal(field(arr, idx.get("收盘价"))));
            bar.setSettlement(parseDecimal(field(arr, idx.get("结算价"))));
            bar.setVolume(parseLong(field(arr, idx.get("成交量"))));
            bar.setOpenInterest(parseLong(field(arr, idx.get("持仓量"))));
            bar.setDelta(parseDecimal(field(arr, idx.get("Delta"))));
            bar.setGamma(parseDecimal(field(arr, idx.get("Gamma"))));
            bar.setVega(parseDecimal(field(arr, idx.get("Vega"))));
            bar.setTheta(parseDecimal(field(arr, idx.get("Theta"))));
            bar.setRho(parseDecimal(field(arr, idx.get("Rho"))));
            bar.setImpliedVolatility(parseDecimal(field(arr, idx.get("隐含波动率"))));

            result.add(bar);
        }

        return result;
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 将行情窗口合并进已有 kline_his：同日覆盖、新日追加、按日期升序
     *
     * @param oldKlines 已有 kline_his 行（可为 null）
     * @param bars      本次取到的日线
     */
    public static MergedKline merge(List<String> oldKlines, List<OptionDailyBarDTO> bars) {

        TreeMap<LocalDate, String> lineByDate = new TreeMap<>();
        TreeMap<LocalDate, BigDecimal> closeByDate = new TreeMap<>();

        // 1、已有历史（保留原文，避免改写历史行的文本格式）
        if (oldKlines != null) {
            for (String line : oldKlines) {
                if (StringUtils.isBlank(line)) {
                    continue;
                }
                String[] arr = line.split(",", -1);
                if (arr.length < 5) {
                    continue;
                }
                LocalDate date = parseDate(arr[0]);
                if (date == null) {
                    continue;
                }
                lineByDate.put(date, line);
                BigDecimal close = parseDecimal(arr[4]);
                if (close != null) {
                    closeByDate.put(date, close);
                }
            }
        }

        // 2、本次行情（同日覆盖；按日期升序逐根计算涨跌，保证前一根已更新）
        TreeMap<LocalDate, OptionDailyBarDTO> barByDate = new TreeMap<>();
        if (bars != null) {
            for (OptionDailyBarDTO bar : bars) {
                if (bar != null && bar.getDate() != null && bar.resolvedClose() != null) {
                    barByDate.put(bar.getDate(), bar);
                }
            }
        }

        int updated = 0;
        for (Map.Entry<LocalDate, OptionDailyBarDTO> e : barByDate.entrySet()) {
            LocalDate date = e.getKey();
            OptionDailyBarDTO bar = e.getValue();

            LocalDate prevDate = closeByDate.lowerKey(date);
            BigDecimal prevClose = prevDate == null ? null : closeByDate.get(prevDate);

            lineByDate.put(date, toKlineLine(bar, prevClose));
            closeByDate.put(date, bar.resolvedClose());
            updated++;
        }

        MergedKline merged = new MergedKline();
        merged.setKlines(new ArrayList<>(lineByDate.values()));
        merged.setUpdatedCount(updated);
        merged.setSnapshot(snapshot(merged.getKlines()));
        return merged;
    }


    /**
     * 单根 日线 -> kline_his 行
     *
     * @param bar       日线
     * @param prevClose 上一根收盘价（可为 null）
     */
    public static String toKlineLine(OptionDailyBarDTO bar, BigDecimal prevClose) {

        BigDecimal close = bar.resolvedClose();
        if (close == null) {
            return null;
        }

        // 零成交日源端 O/H/L 可能是 0（不是空），同样按缺失处理，用有效收盘价合成
        BigDecimal open = positiveOr(bar.getOpen(), close);
        BigDecimal high = positiveOr(bar.getHigh(), close);
        BigDecimal low = positiveOr(bar.getLow(), close);

        long vol = bar.getVolume() == null ? 0L : Math.max(0L, bar.getVolume());
        BigDecimal amo = bar.getAmount() == null ? BigDecimal.ZERO : bar.getAmount();

        BigDecimal rangePct = BigDecimal.ZERO;
        if (low.signum() > 0 && high.signum() >= 0) {
            rangePct = high.divide(low, 10, RoundingMode.HALF_UP)
                           .subtract(BigDecimal.ONE)
                           .multiply(BigDecimal.valueOf(100));
        }

        BigDecimal changePct = BigDecimal.ZERO;
        BigDecimal changePrice = BigDecimal.ZERO;
        if (prevClose != null && prevClose.signum() > 0) {
            changePrice = close.subtract(prevClose);
            changePct = close.divide(prevClose, 10, RoundingMode.HALF_UP)
                             .subtract(BigDecimal.ONE)
                             .multiply(BigDecimal.valueOf(100));
        }

        return String.join(",",
                           bar.getDate().toString(),
                           scale(open, SCALE).toPlainString(),
                           scale(high, SCALE).toPlainString(),
                           scale(low, SCALE).toPlainString(),
                           scale(close, SCALE).toPlainString(),
                           String.valueOf(vol),
                           scale(amo, SCALE).toPlainString(),
                           scale(rangePct, SCALE).toPlainString(),
                           scale(changePct, SCALE).toPlainString(),
                           scale(changePrice, SCALE).toPlainString(),
                           scale(BigDecimal.ZERO, SCALE).toPlainString(),
                           "0",
                           "0");
    }


    /**
     * 从 kline_his 行 解析快照（末根 + 倒数第二根收盘价）
     */
    public static KlineSnapshot snapshot(List<String> klines) {
        if (klines == null || klines.isEmpty()) {
            return null;
        }

        String last = klines.get(klines.size() - 1);
        String prev = klines.size() >= 2 ? klines.get(klines.size() - 2) : null;

        String[] arr = last.split(",", -1);
        if (arr.length < 11) {
            return null;
        }

        KlineSnapshot s = new KlineSnapshot();
        s.setDate(parseDate(arr[0]));
        s.setOpen(parseDecimal(arr[1]));
        s.setHigh(parseDecimal(arr[2]));
        s.setLow(parseDecimal(arr[3]));
        s.setClose(parseDecimal(arr[4]));
        s.setVolume(parseLong(arr[5]));
        s.setAmount(parseDecimal(arr[6]));
        s.setRangePct(parseDecimal(arr[7]));
        s.setChangePct(parseDecimal(arr[8]));
        s.setChangePrice(parseDecimal(arr[9]));
        s.setTurnoverPct(parseDecimal(arr[10]));

        if (prev != null) {
            String[] prevArr = prev.split(",", -1);
            if (prevArr.length >= 5) {
                s.setPrevClose(parseDecimal(prevArr[4]));
            }
        }
        return s;
    }


    // -----------------------------------------------------------------------------------------------------------------


    private static Map<String, Integer> headerIndex(String header) {
        Map<String, Integer> idx = new HashMap<>();
        String[] cols = removeBom(header).split(",", -1);
        for (int i = 0; i < cols.length; i++) {
            idx.put(cols[i].trim(), i);
        }
        return idx;
    }

    private static String field(String[] arr, Integer idx) {
        if (idx == null || idx < 0 || idx >= arr.length) {
            return null;
        }
        return arr[idx];
    }

    private static String removeBom(String text) {
        if (text == null) {
            return null;
        }
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    private static LocalDate parseDate(String val) {
        if (StringUtils.isBlank(val)) {
            return null;
        }
        try {
            return LocalDate.parse(val.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static BigDecimal parseDecimal(String val) {
        if (StringUtils.isBlank(val)) {
            return null;
        }
        try {
            return new BigDecimal(val.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long parseLong(String val) {
        if (StringUtils.isBlank(val)) {
            return null;
        }
        try {
            return new BigDecimal(val.trim()).longValue();
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String blankToNull(String val) {
        return StringUtils.isBlank(val) ? null : val.trim();
    }

    private static BigDecimal positiveOr(BigDecimal val, BigDecimal defaultValue) {
        return val != null && val.signum() > 0 ? val : defaultValue;
    }

    private static BigDecimal scale(BigDecimal val, int scale) {
        return (val == null ? BigDecimal.ZERO : val).setScale(scale, RoundingMode.HALF_UP);
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Data
    public static class MergedKline {

        /**
         * 合并后的 kline_his 行（按日期升序）
         */
        private List<String> klines;

        /**
         * 本次覆盖/追加的根数
         */
        private int updatedCount;

        /**
         * 末根快照
         */
        private KlineSnapshot snapshot;
    }


    @Data
    public static class KlineSnapshot {

        private LocalDate date;

        private BigDecimal open;
        private BigDecimal high;
        private BigDecimal low;
        private BigDecimal close;
        private BigDecimal prevClose;

        private Long volume;
        private BigDecimal amount;

        private BigDecimal rangePct;
        private BigDecimal changePct;
        private BigDecimal changePrice;
        private BigDecimal turnoverPct;
    }
}
