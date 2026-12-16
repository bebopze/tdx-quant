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

    /**
     * 由条件位图反查组合 ID（与 buildAllMasks 的 dense 编号一致）。
     * 非合法组合返回 -1。
     */
    public static long comboIdOfMask(long mask) {
        int[][] groups = BtV2CondV2.BUY_GROUPS;
        int[] digits = new int[groups.length];
        for (int g = 0; g < groups.length; g++) {
            int d = digitOfMask(mask, groups[g]);
            if (d < 0) return -1;
            digits[g] = d;
        }
        if (allZero(digits) || conflict(digits)) return -1;
        return comboIdFromDigits(digits);
    }

    /**
     * 枚举包含 requiredMask 全部条件的组合 ID；超过 limit 时返回 null，调用方回退 SQL 过滤。
     */
    public static List<Long> comboIdsContaining(long requiredMask, int limit) {
        if (requiredMask == 0) return null;
        int[][] groups = BtV2CondV2.BUY_GROUPS;
        int[] required = new int[groups.length];
        for (int g = 0; g < groups.length; g++) {
            int d = digitOfMask(requiredMask, groups[g]);
            if (d == -2) return List.of();
            required[g] = d;
        }
        List<Long> out = new ArrayList<>();
        if (!enumerate(0, new int[groups.length], required, out, limit)) return null;
        return out;
    }

    private static boolean enumerate(int g, int[] digits, int[] required, List<Long> out, int limit) {
        if (out.size() > limit) return false;
        int[][] groups = BtV2CondV2.BUY_GROUPS;
        if (g == groups.length) {
            if (allZero(digits) || conflict(digits)) return true;
            out.add(comboIdFromDigits(digits));
            return out.size() <= limit;
        }
        if (required[g] > 0) {
            digits[g] = required[g];
            return enumerate(g + 1, digits, required, out, limit);
        }
        for (int v = 0; v <= groups[g].length; v++) {
            digits[g] = v;
            if (!enumerate(g + 1, digits, required, out, limit)) return false;
        }
        return true;
    }

    private static long comboIdFromDigits(int[] digits) {
        int[] radices = radices();
        int[] prefix = new int[digits.length];
        long id = 0;
        for (int p = 0; p < digits.length; p++) {
            for (int v = 0; v < digits[p]; v++) {
                prefix[p] = v;
                id += countValidCompletions(prefix, p + 1, radices);
            }
            prefix[p] = digits[p];
        }
        return id;
    }

    private static long countValidCompletions(int[] digits, int p, int[] radices) {
        long total = 1;
        for (int g = p; g < radices.length; g++) total *= radices[g];
        boolean zero = true;
        for (int g = 0; g < p; g++) {
            if (digits[g] != 0) {
                zero = false;
                break;
            }
        }
        long conflict = 0;
        int size2 = radices[2] - 1;
        int size3 = radices[3] - 1;
        if (p <= 2) {
            conflict = (long) Math.min(size2, size3) * total / (radices[2] * radices[3]);
        } else if (p == 3) {
            if (digits[2] > 0 && digits[2] <= size3) {
                long t = 1;
                for (int g = 4; g < radices.length; g++) t *= radices[g];
                conflict = t;
            }
        } else {
            if (digits[2] > 0 && digits[3] > 0 && digits[2] == digits[3]) conflict = total;
        }
        return total - (zero ? 1 : 0) - conflict;
    }

    private static int[] radices() {
        int[][] groups = BtV2CondV2.BUY_GROUPS;
        int[] r = new int[groups.length];
        for (int g = 0; g < groups.length; g++) r[g] = groups[g].length + 1;
        return r;
    }

    private static int digitOfMask(long mask, int[] group) {
        int d = 0;
        for (int i = 0; i < group.length; i++) {
            if ((mask & (1L << group[i])) != 0) {
                if (d > 0) return -2;
                d = i + 1;
            }
        }
        return d;
    }

    private static boolean allZero(int[] digits) {
        for (int d : digits) if (d != 0) return false;
        return true;
    }

    private static boolean conflict(int[] digits) {
        return digits[2] > 0 && digits[3] > 0 && digits[2] == digits[3];
    }

    /**
     * 解释一个无法匹配的关键词：条件不在 V3 空间，或同一组选了多个条件。
     */
    public static String keywordIssue(String keyword) {
        if (keyword == null || keyword.isBlank()) return null;
        String[] tokens = keyword.trim().split("[,，;；\\s]+");
        String[] groupNames = {"C偏离率", "形态", "均线多头", "上均线", "新高", "月多/均线形态", "RPS", "中期涨幅", "首次三红/口袋"};
        List<String> unknown = new ArrayList<>();
        List<String> conflicts = new ArrayList<>();
        java.util.Map<Integer, String> selectedByGroup = new java.util.HashMap<>();
        for (String token : tokens) {
            if (token == null || token.isBlank()) continue;
            String kw = token.toLowerCase();
            long bits = 0L;
            for (java.util.Map.Entry<String, Integer> e : BtV2CondV2.BUY_BIT.entrySet()) {
                if (e.getKey().toLowerCase().contains(kw)) bits |= 1L << e.getValue();
            }
            if (bits == 0L) {
                if (!unknown.contains(token)) unknown.add(token);
                continue;
            }
            if (Long.bitCount(bits) != 1) continue;
            int bit = Long.numberOfTrailingZeros(bits);
            int g = groupOfBit(bit);
            if (g < 0) continue;
            String old = selectedByGroup.putIfAbsent(g, token);
            if (old != null && !old.equals(token)) {
                String pair = old + " 与 " + token + " 属于同一组（" + groupNames[g] + "）";
                if (!conflicts.contains(pair)) conflicts.add(pair);
            }
        }
        if (unknown.isEmpty() && conflicts.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        if (!unknown.isEmpty()) {
            sb.append("当前 V3 条件空间不包含：").append(String.join("、", unknown));
        }
        if (!conflicts.isEmpty()) {
            if (sb.length() > 0) sb.append("；");
            sb.append("V3 组合每组最多选择 1 个条件：").append(String.join("；", conflicts));
        }
        return sb.toString();
    }

    private static int groupOfBit(int bit) {
        int[][] groups = BtV2CondV2.BUY_GROUPS;
        for (int g = 0; g < groups.length; g++) {
            for (int b : groups[g]) if (b == bit) return g;
        }
        return -1;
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
