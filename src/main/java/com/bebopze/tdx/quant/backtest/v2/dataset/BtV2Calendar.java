package com.bebopze.tdx.quant.backtest.v2.dataset;

import java.time.LocalDate;


/**
 * v2 交易日历（升序、去重）。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2Calendar {


    /**
     * yyyyMMdd，升序
     */
    private final int[] ymd;

    private final LocalDate[] dates;


    public BtV2Calendar(int[] ymd) {
        this.ymd = ymd;
        this.dates = new LocalDate[ymd.length];
        for (int i = 0; i < ymd.length; i++) {
            int v = ymd[i];
            dates[i] = LocalDate.of(v / 10000, (v / 100) % 100, v % 100);
        }
    }


    public int size() {
        return ymd.length;
    }

    public int[] ymdArray() {
        return ymd;
    }

    public int ymd(int dayIdx) {
        return ymd[dayIdx];
    }

    public LocalDate date(int dayIdx) {
        return dates[dayIdx];
    }

    public LocalDate firstDate() {
        return dates.length == 0 ? null : dates[0];
    }

    public LocalDate lastDate() {
        return dates.length == 0 ? null : dates[dates.length - 1];
    }


    /**
     * yyyyMMdd → dayIdx（-1 表示非交易日/越界）
     */
    public int indexOf(int ymdValue) {
        int lo = 0;
        int hi = ymd.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int v = ymd[mid];
            if (v == ymdValue) {
                return mid;
            }
            if (v < ymdValue) {
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return -1;
    }

    /**
     * 最近的 <= ymdValue 的 dayIdx（-1 表示早于首个交易日）
     */
    public int floorIndex(int ymdValue) {
        int lo = 0;
        int hi = ymd.length - 1;
        int ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (ymd[mid] <= ymdValue) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }

}
