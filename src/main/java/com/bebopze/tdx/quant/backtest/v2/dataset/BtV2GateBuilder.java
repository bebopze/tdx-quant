package com.bebopze.tdx.quant.backtest.v2.dataset;

import java.util.*;


/**
 * v2 每日门禁构建（纯计算，输入为已加载好的板块/成员/qa/大盘数据）。
 *
 * <p>
 * 逐条对齐 v1：
 * <ul>
 *     <li>LV3 主线板块 = {@code endLevel==1 && (月多||均线预萌出) && RPS红 && SSF多}（{@code TopBlockStrategy.lv3_topBlockCodeSet}）；</li>
 *     <li>topN = 涨停榜 TOP5（值 ≥ 10）+ 百日新高榜 TOP1（值 ≥ 20）（{@code TopBlockStrategy.top1__topBlockCodeSet}，top1TopBlockFlag=false）；</li>
 *     <li>个股 IN 主线板块 = 个股所属板块 ∩ topN 非空（{@code inTopBlock__stockCodeSet}）。</li>
 * </ul>
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2GateBuilder {


    /**
     * 板块行（flags 长度 = 交易日数，0 表示当日无数据）
     */
    public record BlockRow(String code, int endLevel, int type, String codePath, short[] flags) {
    }

    /**
     * 大盘行
     */
    public record MarketRow(int bullBear, int midStatus, double positionPct, double ma50Pct,
                            int lowDay, double stockMonthBullPct, double blockMonthBullPct,
                            int highLowDiff, double rightSellPct) {
    }


    private BtV2GateBuilder() {
    }


    public static BtV2Gates build(int[] ymd,
                                  String[] stockCodes,
                                  List<BlockRow> blocks,
                                  Map<String, List<String>> stockToBlockCodes,
                                  Map<Integer, List<Map.Entry<String, Integer>>> ztListMap,
                                  Map<Integer, List<Map.Entry<String, Integer>>> dtListMap,
                                  Map<Integer, List<Map.Entry<String, Integer>>> highListMap,
                                  Map<Integer, MarketRow> market) {

        int dayCount = ymd.length;
        int stockCount = stockCodes.length;
        int blockCount = blocks.size();

        String[] blockCodes = new String[blockCount];
        short[][] blockFlags = new short[blockCount][dayCount];
        Map<String, Integer> blockIdx = new HashMap<>(blockCount * 2);
        for (int i = 0; i < blockCount; i++) {
            blockCodes[i] = blocks.get(i).code();
            blockIdx.put(blockCodes[i], i);
            short[] flags = blocks.get(i).flags();
            System.arraycopy(flags, 0, blockFlags[i], 0, dayCount);
        }

        // 个股 → 板块（CSR）
        int[] start = new int[stockCount + 1];
        List<Integer> list = new ArrayList<>();
        for (int s = 0; s < stockCount; s++) {
            start[s] = list.size();
            List<String> codes = stockToBlockCodes.getOrDefault(stockCodes[s], Collections.emptyList());
            for (String c : codes) {
                Integer b = blockIdx.get(c);
                if (b != null) {
                    list.add(b);
                }
            }
        }
        start[stockCount] = list.size();
        int[] blockList = new int[list.size()];
        for (int i = 0; i < blockList.length; i++) {
            blockList[i] = list.get(i);
        }

        int words = (stockCount + 63) / 64;
        long[][] inTopBlockBits = new long[dayCount][words];
        double[] positionLimitRate = new double[dayCount];
        byte[] marketFlags = new byte[dayCount];
        double[][] marketArr = new double[dayCount][6];
        String[][] topCodes = new String[dayCount][];

        for (int d = 0; d < dayCount; d++) {
            int ymdValue = ymd[d];

            // 1、LV3 主线板块
            Set<String> lv3 = new LinkedHashSet<>();
            for (int b = 0; b < blockCount; b++) {
                BlockRow row = blocks.get(b);
                if (row.endLevel() != 1) {
                    continue;
                }
                short f = blockFlags[b][d];
                if ((f & BtV2Gates.B_VALID) == 0) {
                    continue;
                }
                boolean month = (f & BtV2Gates.B_MONTH_BULL) != 0 || (f & BtV2Gates.B_MA_PRE_EMERGE) != 0;
                if (month && (f & BtV2Gates.B_RPS_RED) != 0 && (f & BtV2Gates.B_SSF_BULL) != 0) {
                    lv3.add(row.code());
                }
            }

            // 2、涨停榜 / 百日新高榜（仅统计 lv3 内的板块）
            // 与 v1 完全一致：按 qa JSON 顺序 put 进 HashMap（不排序），后续 sorted 是稳定排序
            Map<String, Integer> zt = new HashMap<>();
            if (!lv3.isEmpty()) {
                for (Map.Entry<String, Integer> e : ztListMap.getOrDefault(ymdValue, List.of())) {
                    if (lv3.contains(e.getKey())) {
                        zt.put(e.getKey(), e.getValue());
                    }
                }
                for (Map.Entry<String, Integer> e : dtListMap.getOrDefault(ymdValue, List.of())) {
                    if (lv3.contains(e.getKey())) {
                        zt.merge(e.getKey(), -e.getValue(), Integer::sum);
                    }
                }
            }
            Map<String, Integer> high = new HashMap<>();
            if (!lv3.isEmpty()) {
                for (Map.Entry<String, Integer> e : highListMap.getOrDefault(ymdValue, List.of())) {
                    if (lv3.contains(e.getKey())) {
                        high.put(e.getKey(), e.getValue());
                    }
                }
            }

            // 3、topN = 涨停 TOP5(>=10) + 百日新高 TOP1(>=20)
            Set<String> top = new LinkedHashSet<>();
            zt.entrySet().stream()
              .sorted(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed())
              .limit(5)
              .forEach(e -> {
                  if (e.getValue() >= 10) {
                      top.add(e.getKey());
                  }
              });
            high.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed())
                .limit(1)
                .forEach(e -> {
                    if (e.getValue() >= 20) {
                        top.add(e.getKey());
                    }
                });

            // 4、个股 → IN 主线板块（bitset）
            if (!top.isEmpty()) {
                long[] wordsArr = inTopBlockBits[d];
                for (int s = 0; s < stockCount; s++) {
                    int from = start[s];
                    int to = start[s + 1];
                    for (int k = from; k < to; k++) {
                        if (top.contains(blockCodes[blockList[k]])) {
                            wordsArr[s >>> 6] |= (1L << (s & 63));
                            break;
                        }
                    }
                }
            }
            topCodes[d] = top.toArray(new String[0]);

            // 5、大盘
            MarketRow m = market.get(ymdValue);
            if (m == null) {
                positionLimitRate[d] = 1.0;
                marketFlags[d] = 0;
            } else {
                positionLimitRate[d] = m.positionPct() == 0 ? 0 : m.positionPct() / 100.0;
                byte mf = 0;
                if (m.bullBear() == 2) {
                    mf |= BtV2Gates.M_BEAR;
                }
                if (m.midStatus() == 1) {
                    mf |= BtV2Gates.M_BOTTOM;
                }
                if (m.midStatus() == 2) {
                    mf |= BtV2Gates.M_MID2;
                }
                marketFlags[d] = mf;
                marketArr[d] = new double[]{m.ma50Pct(), m.lowDay(), m.stockMonthBullPct(),
                        m.blockMonthBullPct(), m.highLowDiff(), m.rightSellPct()};
            }
        }

        return new BtV2Gates(dayCount, stockCount, blockCodes, blockFlags, start, blockList,
                             inTopBlockBits, positionLimitRate, marketFlags, marketArr, topCodes);
    }


}
