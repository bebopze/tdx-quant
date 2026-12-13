package com.bebopze.tdx.quant.backtest.v2.dataset;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;


/**
 * v2 股票域（稠密下标 0..N-1，按 id 升序，与数据集记录顺序一一对应）。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2Universe {


    private final long[] ids;
    private final String[] codes;
    private final String[] names;
    private final int[] types;

    private final Map<String, Integer> codeIndex;

    /**
     * 按类型预计算的稠密下标（如 A股=1、ETF=2）
     */
    private final Map<Integer, int[]> typeOrdinals;


    public BtV2Universe(long[] ids, String[] codes, String[] names, int[] types) {
        this.ids = ids;
        this.codes = codes;
        this.names = names;
        this.types = types;

        this.codeIndex = new HashMap<>(Math.max(16, codes.length * 2));
        for (int i = 0; i < codes.length; i++) {
            codeIndex.put(codes[i], i);
        }

        Map<Integer, int[]> tmp = new HashMap<>();
        Arrays.stream(types).distinct().forEach(type -> {
            int n = 0;
            for (int t : types) {
                if (t == type) {
                    n++;
                }
            }
            int[] arr = new int[n];
            int k = 0;
            for (int i = 0; i < types.length; i++) {
                if (types[i] == type) {
                    arr[k++] = i;
                }
            }
            tmp.put(type, arr);
        });
        this.typeOrdinals = tmp;
    }


    public int size() {
        return ids.length;
    }

    public long id(int ordinal) {
        return ids[ordinal];
    }

    public String code(int ordinal) {
        return codes[ordinal];
    }

    public String name(int ordinal) {
        return names[ordinal];
    }

    public int type(int ordinal) {
        return types[ordinal];
    }

    public int indexOf(String code) {
        Integer idx = codeIndex.get(code);
        return idx == null ? -1 : idx;
    }

    public int[] ordinalsOfType(int type) {
        return typeOrdinals.getOrDefault(type, EMPTY);
    }

    private static final int[] EMPTY = new int[0];

}
