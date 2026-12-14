package com.bebopze.tdx.quant.strategy.buy;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.*;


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


    // --------------------------------------------------- 经典买点
    private static final List<String> conKeyList_8 = Lists.newArrayList("首次三线红", "口袋支点");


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
     * 从 5 个条件组中，每组选 0 或 1 个，总共至少选 1 个，生成所有组合
     *
     * @return 所有可能的组合列表
     */
    public static List<Set<String>> generateCombinations() {
        return generateCombinations(1);
    }


    /**
     * 从 5 个条件组中，每组选 0 或 1 个，总共至少选 N（>= 2）个，生成所有组合
     *
     * @param N 支持指定最小数量 N（N>=2）
     * @return
     */
    public static List<Set<String>> generateCombinations(int N) {
        // 至少 1 个
        N = Math.max(1, N);


        Map<String, String> distinct_conMap = distinct_conMap();


        // 有序Set
        Set<Set<String>> resultSet = Sets.newLinkedHashSet();


        // 每组增加一个 null 表示“不选”
        List<String> g1 = new ArrayList<>(conKeyList_1);
        g1.add(0, null); // null 表示本组不选
        List<String> g2 = new ArrayList<>(conKeyList_2);
        g2.add(0, null);
        List<String> g3 = new ArrayList<>(conKeyList_3);
        g3.add(0, null);
        List<String> g4 = new ArrayList<>(conKeyList_4);
        g4.add(0, null);
        List<String> g5 = new ArrayList<>(conKeyList_5);
        g5.add(0, null);
        List<String> g6 = new ArrayList<>(conKeyList_6);
        g6.add(0, null);
        List<String> g7 = new ArrayList<>(conKeyList_7);
        g7.add(0, null);
        List<String> g8 = new ArrayList<>(conKeyList_8);
        g8.add(0, null);


        for (String c1 : g1) {
            for (String c2 : g2) {
                for (String c3 : g3) {
                    for (String c4 : g4) {
                        for (String c5 : g5) {
                            for (String c6 : g6) {
                                for (String c7 : g7) {
                                    for (String c8 : g8) {


                                        Set<String> combo = new HashSet<>();
                                        if (c1 != null) combo.add(c1);
                                        if (c2 != null) combo.add(c2);
                                        if (c3 != null) combo.add(c3);
                                        if (c4 != null) combo.add(c4);
                                        if (c5 != null) combo.add(c5);
                                        if (c6 != null) combo.add(c6);
                                        if (c7 != null) combo.add(c7);
                                        if (c8 != null) combo.add(c8);


                                        // 只保留至少 N（>=2） 个条件的组合
                                        if (combo.size() >= N) {


                                            // 必选组
                                            // combo.addAll(conKeyList_11);


                                            // -------------------------------------------------------------------------


                                            // [MA20多] 包含 [上MA20]     ->     上MA20  需要和  MA20多  去重
                                            distinct_con(combo, distinct_conMap);


                                            // -------------------------------------------------------------------------


                                            resultSet.add(combo);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }


        // 有序
        return resultSet.stream().toList();
    }


    /**
     * [MA20多] 包含 [上MA20]     ->     上MA20  需要和  MA20多  去重
     *
     * @param combo           组合
     * @param distinct_conMap 去重映射
     */
    private static void distinct_con(Set<String> combo, Map<String, String> distinct_conMap) {

        Set<String> toRemove = Sets.newHashSet();
        for (String k : combo) {

            // 如果 combo 中包含 k 的去重项，则移除 k 的去重项
            String distinctKey = distinct_conMap.get(k);
            if (StringUtils.isNotBlank(distinctKey) && combo.contains(distinctKey)) {
                toRemove.add(distinctKey);
            }
        }

        combo.removeAll(toRemove);


        // 去重前：3954599  -  3673799 = 280800
        // 去重后：3673799
    }


    // -----------------------------------------------------------------------------------------------------------------


    public static void main(String[] args) {


        int N = 1;
        List<Set<String>> combinations = generateCombinations(N);


        // 打印
        combinations.forEach(System.out::println);


        System.out.println("\n\n共生成 " + combinations.size() + " 种组合（每组选 0~1，总数 ≥" + N + "）：\n");
    }


}