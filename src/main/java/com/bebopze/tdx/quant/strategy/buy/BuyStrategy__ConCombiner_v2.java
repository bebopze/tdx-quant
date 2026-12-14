package com.bebopze.tdx.quant.strategy.buy;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.*;
import java.util.stream.Stream;
import java.util.function.Consumer;
import java.util.stream.StreamSupport;


/**
 * B策略组合
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@Slf4j
public class BuyStrategy__ConCombiner_v2 {


    // 以下指标 均为     ->     boolean 类型（true-满足条件 / false-不满足条件）


    // --------------------------------------------------- 回踩低吸（C_MA_偏离率<PLL_PCT / H_MA_偏离率<PLL_PCT）


    // 偏离率（PLL_PCT）  value列表
    List<Double> PLL_PCT__LIST = Lists.newArrayList(1.0, 3.0, 5.0);
    private static final double PLL_PCT = 3.0;   // 偏离率 < Math.abs(PLL_PCT);     ->     可配置：1-绝对值(-3,3)；2-原值[0,3)；
    private static final List<String> conKeyList_1 = Lists.newArrayList("C_SSF_偏离率<" + PLL_PCT, "C_MA5_偏离率<" + PLL_PCT, "C_MA10_偏离率<" + PLL_PCT, "C_MA20_偏离率<" + PLL_PCT, "C_MA30_偏离率<" + PLL_PCT, "C_MA50_偏离率<" + PLL_PCT, "C_MA60_偏离率<" + PLL_PCT, "C_MA100_偏离率<" + PLL_PCT, "C_MA120_偏离率<" + PLL_PCT, "C_MA150_偏离率<" + PLL_PCT, "C_MA200_偏离率<" + PLL_PCT, "C_MA250_偏离率<" + PLL_PCT);


    // --------------------------------------------------- 多空
    private static final List<String> conKeyList_2 = Lists.newArrayList("XZZB", "BSQJ");


    // --------------------------------------------------- MA多（MA20多：  C>=MA20 AND MA20>=prev_MA20）
    private static final List<String> conKeyList_3 = Lists.newArrayList("SSF多", "MA5多", "MA10多", "MA20多", "MA30多", "MA50多", "MA60多", "MA100多", "MA120多", "MA150多", "MA200多", "MA250多");


    // --------------------------------------------------- 上MA（上MA20：  C>=MA20）     // 注意：[MA20多] 包含 [上MA20]     ->     上MA20  需要和  MA20多  去重
    private static final List<String> conKeyList_4 = Lists.newArrayList("上SSF", "上MA5", "上MA10", "上MA20", "上MA30", "上MA50", "上MA60", "上MA100", "上MA120", "上MA150", "上MA200", "上MA250");


    // --------------------------------------------------- 新高
    private static final List<String> conKeyList_5 = Lists.newArrayList("N60日新高", "N100日新高", "历史新高", "百日新高");


    // --------------------------------------------------- 均线形态
    private static final List<String> conKeyList_6 = Lists.newArrayList("月多", "均线预萌出", "均线萌出", "小均线多头", "大均线多头", "均线大多头", "均线极多头");


    // --------------------------------------------------- RPS强度
    private static final List<String> conKeyList_7 = Lists.newArrayList("RPS红", "RPS一线红", "RPS双线红", "RPS三线红");


    // --------------------------------------------------- 中期涨幅（默认取：中期涨幅N20）
    private static final List<String> conKeyList_8 = Lists.newArrayList("中期涨幅<35", "中期涨幅<50", "中期涨幅<100");


    // --------------------------------------------------- 经典买点
    private static final List<String> conKeyList_9 = Lists.newArrayList("首次三线红", "口袋支点");


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 全部条件组，顺序即组合输出顺序
     */
    private static final List<List<String>> ALL_GROUPS = List.of(conKeyList_1, conKeyList_2, conKeyList_3, conKeyList_4,
                                                                 conKeyList_5, conKeyList_6, conKeyList_7, conKeyList_8, conKeyList_9);


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * [MA20多] 包含 [上MA20]     ->     上MA20  需要和  MA20多  去重
     *
     * @return
     */
    public static Map<String, String> distinct_conMap() {
        Map<String, String> distinct_conMap = Maps.newHashMap();

        for (String k3 : conKeyList_3) {
            // [MA20多] 包含 [上MA20]     ->     上MA20  需要和  MA20多  去重
            distinct_conMap.put(k3, "上" + k3.replace("多", ""));
        }

        return distinct_conMap;
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 是否买入       =>       AND_conKeySet   ->   全为 true
     *
     * @param conMap
     * @param AND_conKeySet
     * @return
     */
    public static boolean calcCon__AND(Map<String, Boolean> conMap, Set<String> AND_conKeySet) {
        if (MapUtils.isEmpty(conMap) || CollectionUtils.isEmpty(AND_conKeySet)) {
            return false;
        }


        // 随机组 -> AND
        for (String key : AND_conKeySet) {
            // 任意条件 为 false，则返回 false
            if (!Boolean.TRUE.equals(conMap.get(key))) {   // key 缺失 / value=null 都视为 false
                return false;
            }
        }


        // 所有条件 为 true，则返回 true
        return true;
    }


    /**
     * 是否买入       =>       OR_conKeySet   ->   任意为 true
     *
     * @param conMap
     * @param OR_conKeySet
     * @return
     */
    public static boolean calcCon__OR(Map<String, Boolean> conMap, Set<String> OR_conKeySet) {
        if (MapUtils.isEmpty(conMap) || CollectionUtils.isEmpty(OR_conKeySet)) {
            return false;
        }


        // 随机组 -> OR
        for (String or_key : OR_conKeySet) {
            // 任意条件 为 true，则返回 true
            if (Boolean.TRUE.equals(conMap.get(or_key))) {
                return true;
            }
        }


        // 所有条件 为 false，则返回 false
        return false;
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 全量物化阈值：超过后必须使用 stream，拒绝 OOM。
     */
    private static final long MAX_MATERIALIZE = 100_000L;


    /**
     * 兼容旧接口：返回所有组合。
     *
     * <p>当组合数超过 {@link #MAX_MATERIALIZE} 时直接拒绝，避免把数百万/上千万个 Set 全部堆进内存。
     * 调用方应改用 {@link #generateCombinationStream(int)} 做流式消费。</p>
     */
    public static List<Set<String>> generateCombinations() {
        return generateCombinations(1);
    }


    public static List<Set<String>> generateCombinations(int N) {
        N = Math.max(1, N);

        long count = countCombinations(N);
        if (count > MAX_MATERIALIZE) {
            throw new IllegalStateException("BuyStrategy__ConCombiner_v2 组合数过大：" + count + "，禁止全量物化，请使用 generateCombinationStream(" + N + ") 流式处理");
        }

        return generateCombinationStream(N).toList();
    }


    /**
     * 流式生成组合：不把全部组合放进内存。
     *
     * <p>9 组条件全量笛卡尔积约 1580 万种（N>=3 约 1581 万），必须由消费者逐步 take。</p>
     */
    public static Stream<Set<String>> generateCombinationStream(int N) {
        final int minCount = Math.max(1, N);
        final List<List<String>> groups = conditionGroups();
        final Map<String, String> distinct_conMap = distinct_conMap();
        final int[] indices = new int[groups.size()];
        final boolean[] exhausted = {false};

        Spliterator<Set<String>> spliterator = new Spliterators.AbstractSpliterator<>(Long.MAX_VALUE, Spliterator.ORDERED) {
            @Override
            public boolean tryAdvance(Consumer<? super Set<String>> action) {
                while (!exhausted[0]) {
                    // 保持“组顺序 + 组内顺序”的确定性；每个组合使用有序 Set
                    Set<String> combo = new LinkedHashSet<>();
                    for (int g = 0; g < groups.size(); g++) {
                        String v = groups.get(g).get(indices[g]);
                        if (v != null) combo.add(v);
                    }
                    advance(indices, groups, exhausted);
                    if (combo.size() >= minCount && !hasDistinctConflict(combo, distinct_conMap)) {
                        action.accept(combo);
                        return true;
                    }
                }
                return false;
            }
        };
        return StreamSupport.stream(spliterator, false);
    }


    /**
     * 条件组（每组 index=0 为 null，表示本组不选）。
     */
    private static List<List<String>> conditionGroups() {
        List<List<String>> groups = new ArrayList<>();

        for (List<String> source : ALL_GROUPS) {


            // 每组增加一个 null 表示“不选”
            List<String> g = new ArrayList<>(source);
            g.add(0, null); // null 表示本组不选

            groups.add(g);
        }

        return groups;
    }

    private static void advance(int[] indices, List<List<String>> groups, boolean[] exhausted) {
        for (int g = groups.size() - 1; g >= 0; g--) {
            indices[g]++;
            if (indices[g] < groups.get(g).size()) return;
            indices[g] = 0;
        }
        exhausted[0] = true;
    }


    /**
     * 计算满足“去重后选中条件数 >= N”的唯一组合数。
     *
     * <p>g3（MAxx多）与 g4（上MAxx）成对冲突；合并统计“不双选”的组合数，避免全量物化。</p>
     */
    public static long countCombinations(int N) {
        N = Math.max(1, N);
        int g3 = conKeyList_3.size();
        int g4 = conKeyList_4.size();
        int conflictPairs = Math.min(g3, g4);

        Map<Integer, Long> dp = new HashMap<>();
        // 合并组：0 个；1 个（g3 或 g4）；2 个（两端任选但不能成对冲突）
        dp.put(0, 1L);
        dp.put(1, (long) (g3 + g4));
        dp.put(2, (long) g3 * g4 - conflictPairs);

        List<List<String>> groups = conditionGroups();
        for (int gi = 0; gi < groups.size(); gi++) {
            if (gi == 2 || gi == 3) continue;
            int options = groups.get(gi).size() - 1;
            Map<Integer, Long> nd = new HashMap<>();
            for (Map.Entry<Integer, Long> e : dp.entrySet()) {
                nd.merge(e.getKey(), e.getValue(), Long::sum);
                if (options > 0) nd.merge(e.getKey() + 1, e.getValue() * options, Long::sum);
            }
            dp = nd;
        }
        long total = 0;
        for (Map.Entry<Integer, Long> e : dp.entrySet()) {
            if (e.getKey() >= N) total += e.getValue();
        }
        return total;
    }


    /**
     * 只判断当前组合是否同时包含 MAxx多 与对应的 上MAxx，不修改组合，也不产生重复元素。
     *
     * - [MA20多] 包含 [上MA20]     ->     上MA20  需要和  MA20多  去重
     *
     * @param combo           组合
     * @param distinct_conMap 去重映射
     */
    private static boolean hasDistinctConflict(Set<String> combo, Map<String, String> distinct_conMap) {
        for (String k : combo) {

            // 如果 combo 中包含 k 的去重项，则移除 k 的去重项
            String distinctKey = distinct_conMap.get(k);
            if (StringUtils.isNotBlank(distinctKey) && combo.contains(distinctKey)) {
                return true;
            }
        }
        return false;
    }


    // 去重前 N=1：15,818,399；去重后 N=1：14,695,199
    // 去重前 N=3：15,816,924；去重后 N=3：14,693,736
    // 采用“跳过双选组合”的规范形式，流式不物化全部组合，避免 HashSet<Set> OOM。


    // -----------------------------------------------------------------------------------------------------------------


    public static void main(String[] args) {

        int N = 1;
        long count = countCombinations(N);
        System.out.println("去重后组合数（N>=" + N + "）：" + count);


        long count_N = generateCombinationStream(N).count();
        generateCombinationStream(N).limit(20).forEach(System.out::println);
        System.out.println("流式实际组合数：" + count_N);
    }


}