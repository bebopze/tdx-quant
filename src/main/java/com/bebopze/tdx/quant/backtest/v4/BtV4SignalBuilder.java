package com.bebopze.tdx.quant.backtest.v4;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Calendar;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Codec;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.common.constant.UpdateTypeEnum;
import com.bebopze.tdx.quant.common.domain.dto.kline.ExtDataDTO;
import com.bebopze.tdx.quant.dal.entity.BaseStockDO;
import com.bebopze.tdx.quant.dal.service.IBaseStockService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;


/**
 * v4 信号缓存构建器。
 *
 * <p>从 base_stock 的 <b>完整历史</b> K 线 + ext_data 计算动量/妖股信号，结果按 v2 数据集的
 * 股票顺序、交易日顺序写成 day-major 缓存。</p>
 *
 * <p>为什么不直接用 v2 数据集自身的数据：v2 数据集只保存日期区间内数据，而公式中的
 * {@code COUNT(下MA(200),200)}、{@code COUNT(倍量,5)}、{@code COUNT(涨停,5)}
 * 以及“信号 false→true 的新轮次”都需要回测区间之前的历史。v4 独立构建完整历史信号，
 * 不改 v2/v3 数据集 Schema。</p>
 *
 * @author: bebopze
 * @date: 2026/12/30
 */
@Slf4j
@Service
public class BtV4SignalBuilder {

    private final IBaseStockService baseStockService;

    /**
     * ext_data 行字段下标（按 ExtDataDTO 声明顺序）
     */
    private static final int EXT_DATE_IDX = 0;
    private static final int EXT_GAIN_N50_IDX;
    private static final int EXT_VOLUME_IDX;
    private static final int EXT_LIMIT_UP_IDX;
    private static final int EXT_MA_PRE_EMERGE_IDX;
    private static final int EXT_MA_SMALL_BULL_IDX;
    private static final int EXT_RPS_RED_IDX;
    private static final int EXT_HIGH_N100_IDX;
    private static final int EXT_FIELD_COUNT;

    /**
     * Kline 行字段下标（按 KlineDTO 序列化顺序）
     */
    private static final int K_DATE_IDX = 0;
    private static final int K_OPEN_IDX = 1;
    private static final int K_HIGH_IDX = 2;
    private static final int K_LOW_IDX = 3;
    private static final int K_CLOSE_IDX = 4;

    static {
        Field[] extFields = ExtDataDTO.class.getDeclaredFields();
        Map<String, Integer> extIndex = new HashMap<>();
        for (int i = 0; i < extFields.length; i++) {
            extIndex.put(extFields[i].getName(), i);
        }
        EXT_GAIN_N50_IDX = extIndex.get("中期涨幅N50");
        EXT_VOLUME_IDX = extIndex.get("放量");
        EXT_LIMIT_UP_IDX = extIndex.get("涨停");
        EXT_MA_PRE_EMERGE_IDX = extIndex.get("均线预萌出");
        EXT_MA_SMALL_BULL_IDX = extIndex.get("小均线多头");
        EXT_RPS_RED_IDX = extIndex.get("RPS红");
        EXT_HIGH_N100_IDX = extIndex.get("N100日新高");
        EXT_FIELD_COUNT = extFields.length;
    }


    public BtV4SignalBuilder(IBaseStockService baseStockService) {
        this.baseStockService = baseStockService;
    }


    /**
     * 确保信号缓存存在并返回。
     */
    public BtV4SignalStore ensure(BtV2Dataset ds) throws Exception {
        BtV4SignalStore cached = BtV4SignalStore.loadOrNull(ds);
        if (cached != null) {
            return cached;
        }

        synchronized (this) {
            cached = BtV4SignalStore.loadOrNull(ds);
            if (cached != null) {
                return cached;
            }
            return build(ds);
        }
    }


    private BtV4SignalStore build(BtV2Dataset ds) throws Exception {
        long t0 = System.currentTimeMillis();
        BtV2Calendar calendar = ds.calendar();
        int dayCount = ds.dayCount();
        int stockCount = ds.stockCount();
        int firstYmd = calendar.ymd(0);

        byte[] signals = new byte[Math.multiplyExact(dayCount, stockCount)];
        byte[] initSignals = new byte[stockCount];

        long lastId = 0L;
        int pageSize = 16;
        int scanned = 0;
        int used = 0;

        while (true) {
            List<BaseStockDO> page = baseStockService.listByCursor(UpdateTypeEnum.ALL_RANGE, Set.of(1), lastId, pageSize);
            if (page == null || page.isEmpty()) {
                break;
            }
            for (BaseStockDO stock : page) {
                lastId = stock.getId();
                scanned++;

                int ordinal = ds.universe().indexOf(stock.getCode());
                if (ordinal < 0) {
                    continue;
                }

                // 完整历史 K 线 + ext_data
                TreeMap<Integer, double[]> kline = parseKline(stock);
                if (kline.isEmpty()) {
                    continue;
                }
                Map<Integer, ExtRow> ext = parseExt(stock);

                int n = kline.size();
                double[] open = new double[n];
                double[] high = new double[n];
                double[] low = new double[n];
                double[] close = new double[n];
                int[] 放量 = new int[n];
                boolean[] 涨停 = new boolean[n];
                boolean[] 小均线多头 = new boolean[n];
                boolean[] 均线预萌出 = new boolean[n];
                boolean[] RPS红 = new boolean[n];
                boolean[] N100日新高 = new boolean[n];
                double[] 中期涨幅N50 = new double[n];

                int i = 0;
                for (Map.Entry<Integer, double[]> e : kline.entrySet()) {
                    int ymd = e.getKey();
                    double[] ohlc = e.getValue();
                    open[i] = ohlc[0];
                    high[i] = ohlc[1];
                    low[i] = ohlc[2];
                    close[i] = ohlc[3];

                    ExtRow er = ext.get(ymd);
                    if (er != null) {
                        放量[i] = er.放量;
                        涨停[i] = er.涨停;
                        小均线多头[i] = er.小均线多头;
                        均线预萌出[i] = er.均线预萌出;
                        RPS红[i] = er.RPS红;
                        N100日新高[i] = er.N100日新高;
                        中期涨幅N50[i] = er.中期涨幅N50;
                    } else {
                        中期涨幅N50[i] = Double.NaN;
                    }
                    i++;
                }

                BtV4SignalCalculator.Result sig = BtV4SignalCalculator.compute(
                        open, high, low, close, 放量,
                        涨停, 小均线多头, 均线预萌出, RPS红, N100日新高, 中期涨幅N50);

                // 回测首日前最后一条可用 K 线的信号状态
                int lastBeforeIdx = -1;
                int barIdx = 0;
                for (Integer ymd : kline.keySet()) {
                    if (ymd < firstYmd) {
                        lastBeforeIdx = barIdx;
                    }
                    barIdx++;
                }
                byte init = 0;
                if (lastBeforeIdx >= 0) {
                    if (sig.momentum[lastBeforeIdx]) init |= 1;
                    if (sig.yao[lastBeforeIdx]) init |= 2;
                }
                initSignals[ordinal] = init;

                // 写入回测区间内的信号（day-major）
                barIdx = 0;
                for (Integer ymd : kline.keySet()) {
                    int d = calendar.indexOf(ymd);
                    if (d >= 0) {
                        byte b = 0;
                        if (sig.momentum[barIdx]) b |= 1;
                        if (sig.yao[barIdx]) b |= 2;
                        signals[d * stockCount + ordinal] = b;
                    }
                    barIdx++;
                }
                used++;
            }
            log.info("BtV4 signal build     >>>     scanned : {} , used : {} , elapsed : {}s",
                     scanned, used, (System.currentTimeMillis() - t0) / 1000);
        }

        BtV4SignalStore.save(ds, signals, initSignals);
        log.info("BtV4 signal build end     >>>     stocks : {} , days : {} , scanned : {} , elapsed : {}s",
                 stockCount, dayCount, scanned, (System.currentTimeMillis() - t0) / 1000);
        return new BtV4SignalStore(dayCount, stockCount, signals, initSignals);
    }


    private static TreeMap<Integer, double[]> parseKline(BaseStockDO stock) {
        TreeMap<Integer, double[]> map = new TreeMap<>();
        addKlineRows(stock.getKlineHisStr(), map);
        addKlineRows(stock.getKlineNdStr(), map);
        return map;
    }


    private static void addKlineRows(String json, TreeMap<Integer, double[]> map) {
        if (json == null || json.isEmpty()) {
            return;
        }
        List<String> rows = JSON.parseArray(json, String.class);
        for (String row : rows) {
            String[] a = row.split(",", -1);
            if (a.length <= K_CLOSE_IDX) {
                continue;
            }
            int ymd = BtV2Codec.parseYmd(row);
            if (ymd < 0) {
                continue;
            }
            map.put(ymd, new double[]{
                    parseDouble(a[K_OPEN_IDX]),
                    parseDouble(a[K_HIGH_IDX]),
                    parseDouble(a[K_LOW_IDX]),
                    parseDouble(a[K_CLOSE_IDX])
            });
        }
    }


    private static Map<Integer, ExtRow> parseExt(BaseStockDO stock) {
        Map<Integer, ExtRow> map = new HashMap<>();
        addExtRows(stock.getExtDataHisStr(), map, stock.getCode());
        addExtRows(stock.getExtDataNdStr(), map, stock.getCode());
        return map;
    }


    private static void addExtRows(String json, Map<Integer, ExtRow> map, String code) {
        if (json == null || json.isEmpty()) {
            return;
        }
        List<String> rows = JSON.parseArray(json, String.class);
        for (String row : rows) {
            String[] a = row.split(",", -1);
            if (a.length != EXT_FIELD_COUNT) {
                throw new IllegalStateException(String.format(
                        "ext_data 字段数不一致（stock=%s, expected=%d, actual=%d），请先执行 refresh/klineAll 全量重建 ext_data",
                        code, EXT_FIELD_COUNT, a.length));
            }
            int ymd = BtV2Codec.parseYmd(row);
            if (ymd < 0) {
                continue;
            }
            ExtRow er = new ExtRow();
            er.放量 = parseInt(a[EXT_VOLUME_IDX]);
            er.涨停 = "1".equals(a[EXT_LIMIT_UP_IDX]);
            er.均线预萌出 = "1".equals(a[EXT_MA_PRE_EMERGE_IDX]);
            er.小均线多头 = "1".equals(a[EXT_MA_SMALL_BULL_IDX]);
            er.RPS红 = "1".equals(a[EXT_RPS_RED_IDX]);
            er.N100日新高 = "1".equals(a[EXT_HIGH_N100_IDX]);
            er.中期涨幅N50 = parseDouble(a[EXT_GAIN_N50_IDX]);
            map.put(ymd, er);
        }
    }


    private static double parseDouble(String s) {
        if (s == null || s.isEmpty()) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }


    private static int parseInt(String s) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }


    private static final class ExtRow {
        int 放量;
        boolean 涨停;
        boolean 小均线多头;
        boolean 均线预萌出;
        boolean RPS红;
        boolean N100日新高;
        double 中期涨幅N50;
    }

}
