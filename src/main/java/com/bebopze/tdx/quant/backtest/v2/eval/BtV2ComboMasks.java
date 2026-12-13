package com.bebopze.tdx.quant.backtest.v2.eval;

import com.bebopze.tdx.quant.strategy.buy.BuyStrategy__ConCombiner;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;


/**
 * v2 组合掩码。
 *
 * <p>
 * 直接复用 v1 的 {@link BuyStrategy__ConCombiner#generateCombinations(int)}（只读调用），
 * 保证 v2 与 v1 的组合集合**完全一致**（当前 N=3 → 867 个），再把每个组合编译成一个 {@code long} 掩码。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2ComboMasks {


    private BtV2ComboMasks() {
    }


    public record MaskedCombo(String buyStrategy, long mask, Set<String> keys) {
    }


    /**
     * 生成全部组合掩码（默认 N=3，与 v1 {@code execBacktest} 一致）
     */
    public static List<MaskedCombo> all(int minConditionCount) {
        List<Set<String>> combos = BuyStrategy__ConCombiner.generateCombinations(minConditionCount);
        return toMasked(combos);
    }


    public static List<MaskedCombo> toMasked(List<Set<String>> combos) {
        List<MaskedCombo> list = new ArrayList<>(combos.size());
        for (Set<String> combo : combos) {
            list.add(of(combo));
        }
        return list;
    }


    public static MaskedCombo of(Set<String> combo) {
        long mask = 0L;
        Set<String> unsupported = new LinkedHashSet<>();

        for (String key : combo) {
            Integer bit = BtV2Cond.KEY_TO_BIT.get(key);
            if (bit == null) {
                unsupported.add(key);
                continue;
            }
            mask |= (1L << bit);
        }

        if (!unsupported.isEmpty()) {
            throw new IllegalStateException(
                    "v2 不支持以下 B 策略条件（v1 已新增？请同步 BtV2Cond / BtV2Evaluator）：" + unsupported);
        }

        return new MaskedCombo(String.join(",", new LinkedHashSet<>(combo)), mask, new LinkedHashSet<>(combo));
    }

}
