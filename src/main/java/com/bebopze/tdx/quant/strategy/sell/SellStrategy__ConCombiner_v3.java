package com.bebopze.tdx.quant.strategy.sell;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import lombok.extern.slf4j.Slf4j;

import java.util.*;


/**
 * S策略组合
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@Slf4j
public class SellStrategy__ConCombiner_v3 {


    // 以下指标 均为     ->     boolean 类型（true-满足条件 / false-不满足条件）


    // --------------------------------------------------- 冲高高抛（C_MA_偏离率>PLL_PCT / H_MA_偏离率>PLL_PCT）


    // 27/35/46/55/65/69/78

    // 偏离率（PLL_PCT）  value列表
    // List<Double> PLL_PCT__LIST = Lists.newArrayList(25.0, 35.0, 45.0, 55.0);
    // private static final double PLL_PCT = 25;
    private static final List<String> conKeyList_1 = Lists.newArrayList("H_SSF_偏离率>25", "H_MA5_偏离率>15", "H_MA10_偏离率>25", "H_MA20_偏离率>30", "H_MA30_偏离率>35", "H_MA50_偏离率>50", "H_MA60_偏离率>60", "H_MA100_偏离率>80"/*, "H_MA120_偏离率>" + PLL_PCT, "H_MA150_偏离率>" + PLL_PCT, "H_MA200_偏离率>" + PLL_PCT, "H_MA250_偏离率>" + PLL_PCT*/);


    // --------------------------------------------------- S_指标
    private static final List<String> conKeyList_2 = Lists.newArrayList("上影大阴", "高位爆量上影大阴");


    // --------------------------------------------------- MA空（MA20空：  C<MA20 AND MA20<prev_MA20）
    private static final List<String> conKeyList_3 = Lists.newArrayList("SSF空", "MA5空", "MA10空", "MA20空", "MA30空", "MA50空", "MA60空", "MA100空", "MA120空", "MA150空", "MA200空", "MA250空");


    // --------------------------------------------------- 月空（月空：  月多=false）
    private static final List<String> conKeyList_4 = Lists.newArrayList("月空");


    // --------------------------------------------------- 下MA（下MA20：  C<MA20）
    private static final List<String> conKeyList_5 = Lists.newArrayList("下SSF", "下MA5", "下MA10", "下MA20", "下MA30", "下MA50", "下MA60", "下MA100", "下MA120", "下MA150", "下MA200", "下MA250");


    // =================================================================================================================


    // --------------------------------------------------- 盈利策略（个股持仓 盈利>YL_PCT）


    // 盈利（YL_PCT）  value列表
    List<Double> YL_PCT__LIST = Lists.newArrayList(30.0, 50.0, 75.0, 100.0);
    private static final double YL_PCT = 50;
    private static final Set<String> conKeyList_6 = Sets.newHashSet("盈亏>" + YL_PCT);


    // --------------------------------------------------- 亏损策略（个股持仓 亏损<KS_PCT）


    // 亏损（KS_PCT）  value列表
    List<Double> KS_PCT__LIST = Lists.newArrayList(-5.0, -7.0, -10.0, -13.0);
    private static final double KS_PCT = -7;
    private static final Set<String> conKeyList_7 = Sets.newHashSet("盈亏<" + KS_PCT);


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 是否卖出       =>       conList   ->   任一 true
     *
     * @param conKeySet
     * @param conMap
     * @return
     */
    public static boolean calcCon(Set<String> conKeySet, Map<String, Boolean> conMap) {


        for (String key : conKeySet) {
            try {
                if (conMap.get(key)) {
                    return true;
                }
            } catch (Exception ex) {
                log.error("calcCon - err     >>>     conKeySet : {} , errMsg : {}", conKeySet, ex.getMessage(), ex);
                return false;
            }
        }

        return false;
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 从 5 个条件组中，每组选 0 或 1 个，总共至少选 2 个，生成所有组合
     *
     * @return 所有可能的组合列表
     */
    public static List<Set<String>> generateCombinations() {
        return generateCombinations(1);
    }


    /**
     * 从 5 个条件组中，每组选 0 或 1 个，总共至少选 N（>= 1）个，生成所有组合
     *
     * @param N 支持指定最小数量 N（N>=1）
     * @return
     */
    public static List<Set<String>> generateCombinations(int N) {
        N = Math.max(1, N); // 至少 1 个


        List<Set<String>> result = new ArrayList<>();

        // 每组增加一个 null 表示“不选”
        Set<String> g1 = new HashSet<>(conKeyList_1);
        g1.add(null); // null 表示本组不选
        Set<String> g2 = new HashSet<>(conKeyList_2);
        g2.add(null);
        Set<String> g3 = new HashSet<>(conKeyList_3);
        g3.add(null);
        Set<String> g4 = new HashSet<>(conKeyList_4);
        g4.add(null);
        Set<String> g5 = new HashSet<>(conKeyList_5);
        g5.add(null);
        Set<String> g6 = new HashSet<>(conKeyList_6);
        g6.add(null);
        Set<String> g7 = new HashSet<>(conKeyList_7);
        g7.add(null);


        for (String c1 : g1) {
            for (String c2 : g2) {
                for (String c3 : g3) {
                    for (String c4 : g4) {
                        for (String c5 : g5) {
                            for (String c6 : g6) {
                                for (String c7 : g7) {


                                    Set<String> combo = new HashSet<>();
                                    if (c1 != null) combo.add(c1);
                                    if (c2 != null) combo.add(c2);
                                    if (c3 != null) combo.add(c3);
                                    if (c4 != null) combo.add(c4);
                                    if (c5 != null) combo.add(c5);
                                    if (c6 != null) combo.add(c6);
                                    if (c7 != null) combo.add(c7);


                                    // 只保留至少 N（>=2） 个条件的组合
                                    if (combo.size() >= N) {


                                        // 必选组  必须包含 c11
                                        // combo.addAll(conKeyList_11);


                                        result.add(combo);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }


        return result;
    }


    // -----------------------------------------------------------------------------------------------------------------


    // 测试
    public static void main(String[] args) {


        int N = 1;
        List<Set<String>> combinations = generateCombinations(N);


        // 打印
        combinations.forEach(System.out::println);


        System.out.println("\n\n共生成 " + combinations.size() + " 种组合（每组选 0~1，总数 ≥" + N + "）：\n");
    }

}