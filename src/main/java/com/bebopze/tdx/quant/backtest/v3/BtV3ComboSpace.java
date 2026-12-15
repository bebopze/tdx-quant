package com.bebopze.tdx.quant.backtest.v3;

import com.bebopze.tdx.quant.backtest.v2.eval.BtV2CondV2;

import java.util.ArrayList;
import java.util.List;

/**
 * V3 组合空间（9 组 58 条件，N=1，跳过 MAxx多/上MAxx 同时选中的重复分支）。
 *
 * <p>热路径只使用 long mask，不创建 Set&lt;String&gt; 或组合名称。</p>
 */
public final class BtV3ComboSpace {

    public static final int CHUNK_SIZE = 50_000;
    public static final int N = 1;

    private BtV3ComboSpace() {
    }

    public static final class Masks {
        public final long[] data;
        public final int size;

        Masks(long[] data, int size) {
            this.data = data;
            this.size = size;
        }
    }

    /**
     * 按确定顺序生成全部唯一组合。
     */
    public static Masks buildAllMasks() {
        int[][] groups = BtV2CondV2.BUY_GROUPS;
        int[] idx = new int[groups.length];
        // 上界 = Π(组大小+1)，不保存临时 Set
        int[] radix = new int[groups.length];
        long product = 1;
        for (int g = 0; g < groups.length; g++) {
            radix[g] = groups[g].length + 1;
            product *= radix[g];
        }
        if (product > Integer.MAX_VALUE) throw new IllegalStateException("组合空间过大：" + product);
        long[] out = new long[(int) product];
        int count = 0;

        while (true) {
            boolean conflict = idx[2] > 0 && idx[2] == idx[3];
            int selected = 0;
            for (int x : idx) if (x > 0) selected++;
            if (!conflict && selected >= N) {
                long mask = 0L;
                for (int g = 0; g < groups.length; g++) {
                    if (idx[g] > 0) mask |= 1L << groups[g][idx[g] - 1];
                }
                out[count++] = mask;
            }

            int g = groups.length - 1;
            while (g >= 0) {
                idx[g]++;
                if (idx[g] < radix[g]) break;
                idx[g] = 0;
                g--;
            }
            if (g < 0) break;
        }

        if (count != 14_695_199) {
            throw new IllegalStateException("V3 组合数异常：" + count + "，期望 14695199");
        }
        return new Masks(out, count);
    }

    public static String comboName(long mask) {
        StringBuilder sb = new StringBuilder();
        int bit = 0;
        while (mask != 0L) {
            if ((mask & 1L) != 0) {
                if (sb.length() > 0) sb.append(',');
                sb.append(BtV2CondV2.BUY_NAMES[bit]);
            }
            mask >>>= 1;
            bit++;
        }
        return sb.toString();
    }

    public static List<String> comboNameList(long mask) {
        List<String> names = new ArrayList<>();
        int bit = 0;
        while (mask != 0L) {
            if ((mask & 1L) != 0) names.add(BtV2CondV2.BUY_NAMES[bit]);
            mask >>>= 1;
            bit++;
        }
        return names;
    }
}
