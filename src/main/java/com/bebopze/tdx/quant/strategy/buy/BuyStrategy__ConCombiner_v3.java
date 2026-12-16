package com.bebopze.tdx.quant.strategy.buy;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.MapUtils;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;


/**
 * B策略组合
 *
 * <p>
 * 流式生成：{@link #forEachCombination(int, Consumer)} —— 内存 O(1)，顺序确定，结果天然去重。
 * 每组选 0 或 1 个，最终条件数 >= N。
 * 去重规则：[MAx多] 包含 [上MAx]，同时出现时保留 [MAx多]（AND 语义）。
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@Slf4j
public class BuyStrategy__ConCombiner_v3 {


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


    // ----------------------------------------------- 必选组（AND）------------------------------------------------------


    // XZZB,SSF多,C_SSF_偏离率<5,中期涨幅<100,MA200多


    // private static final List<String> REQUIRED_conKeyList = Lists.newArrayList("XZZB", "SSF多", "C_SSF_偏离率<5", "中期涨幅<100", "MA200多");


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 强 -> 弱：[MAx多] 包含 [上MAx]
     */
    public static Map<String, String> distinct_conMap() {
        Map<String, String> distinct_conMap = Maps.newHashMap();
        for (String k3 : conKeyList_3) {
            distinct_conMap.put(k3, "上" + k3.replace("多", ""));
        }
        return distinct_conMap;
    }


    /**
     * 弱 -> 强
     */
    public static Map<String, String> weakToStrong_conMap() {
        Map<String, String> m = Maps.newHashMap();
        distinct_conMap().forEach((strong, weak) -> m.put(weak, strong));
        return m;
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
        for (String key : OR_conKeySet) {
            // 任意条件 为 true，则返回 true
            if (Boolean.TRUE.equals(conMap.get(key))) {
                return true;
            }
        }


        // 所有条件 为 false，则返回 false
        return false;
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 流式遍历所有组合（内存 O(1)）
     *
     * <ul>
     *   <li>每组选 0 或 1 个，最终条件数 >= N</li>
     *   <li>天然去重：选 [上MAx] 时若 [MAx多] 已在组合中则跳过</li>
     *   <li>顺序确定：按 ALL_GROUPS 嵌套顺序，combo 内部按组顺序（LinkedHashSet）</li>
     * </ul>
     *
     * @param N        最少条件数（>=1）
     * @param consumer 消费每个组合；combo 为 LinkedHashSet，每次调用传入新对象
     */
    public static void forEachCombination(int N, Consumer<Set<String>> consumer) {
        // 至少 1 个
        N = Math.max(1, N);

        Map<String, String> strongToWeak = distinct_conMap();
        Map<String, String> weakToStrong = weakToStrong_conMap();


        dfs(ALL_GROUPS, 0, new LinkedHashSet<>(), N, strongToWeak, weakToStrong, consumer);
    }


    private static void dfs(List<List<String>> groups, int gi,
                            Set<String> current, int N,
                            Map<String, String> strongToWeak,
                            Map<String, String> weakToStrong,
                            Consumer<Set<String>> consumer) {


        if (gi == groups.size()) {
            if (current.size() >= N) {
                consumer.accept(new LinkedHashSet<>(current));
            }
            return;
        }


        // 剪枝：剩余每组最多选 1 个
        int remaining = groups.size() - gi;
        if (current.size() + remaining < N) {
            return;
        }


        // 本组不选
        dfs(groups, gi + 1, current, N, strongToWeak, weakToStrong, consumer);


        // 本组选一个（跳过与已选有包含关系的）
        for (String opt : groups.get(gi)) {
            if (hasInclusionConflict(opt, current, strongToWeak, weakToStrong)) {
                continue;
            }
            current.add(opt);
            dfs(groups, gi + 1, current, N, strongToWeak, weakToStrong, consumer);
            current.remove(opt);
        }
    }


    /**
     * 判断 opt 与 current 中已选项是否存在包含关系（强/弱同时出现）
     */
    private static boolean hasInclusionConflict(String opt, Set<String> current,
                                                Map<String, String> strongToWeak,
                                                Map<String, String> weakToStrong) {

        // opt 是强项，其弱项已在
        String weakOfOpt = strongToWeak.get(opt);
        if (weakOfOpt != null && current.contains(weakOfOpt)) {
            return true;
        }

        // opt 是弱项，其强项已在
        String strongOfOpt = weakToStrong.get(opt);
        return strongOfOpt != null && current.contains(strongOfOpt);
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * ⚠️ 兼容入口：返回全量 List，内存 O(结果数)，1582 万组合请勿直接调用
     * 优先使用 {@link #forEachCombination(int, Consumer)}。
     */
    @Deprecated
    public static List<Set<String>> generateCombinations() {
        return generateCombinations(1);
    }

    @Deprecated
    public static List<Set<String>> generateCombinations(int N) {
        List<Set<String>> result = Lists.newArrayList();
        forEachCombination(N, result::add);
        return result;
    }


    // -----------------------------------------------------------------------------------------------------------------


    public static void main(String[] args) {

        int N = 1;
        long[] count = {0};


//        Set comboSet = Arrays.stream("N60日新高,XZZB,SSF多,均线预萌出,C_SSF_偏离率<3.0,MA200多,中期涨幅<35".split(",")).collect(Collectors.toSet());
//        Set comboSet2 = Arrays.stream("XZZB,BSQJ".split(",")).collect(Collectors.toSet());


        forEachCombination(N, combo -> {
            count[0]++;
            if (count[0] <= 20) {
                System.out.println(combo);
            }


//            if (combo.equals(comboSet2)) {
//                log.info("找到目标组合：{}", combo);
//            }
        });


        System.out.println("\n共生成 " + count[0] + " 种组合（去重后 >= " + N + "）");
    }


}