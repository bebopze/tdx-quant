package com.bebopze.tdx.quant.optionbs;

import com.bebopze.tdx.quant.optionbs.OptionBtModels.Signal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;


/**
 * 期权 BS 回测的信号日期偏移与局部冲突降级。
 *
 * <p>设计口径（2027-01-01 确认）：</p>
 * <ul>
 *     <li>只从当前 {@code qa_market_mid_cycle} 提取规范化顶/底事件，不重算信号公式；</li>
 *     <li>偏移只改变事件的生效日期，源日期保留；顶/底事件的全部交易阶段都使用生效日期；</li>
 *     <li>按原始事件顺序检查相邻顶/底事件，偏移后日期必须严格递增；</li>
 *     <li>冲突时仅对参与的顶/底事件，把“当前实际偏移”向 0 取整减半，重复至不冲突；</li>
 *     <li>不把整个回测区间的全部事件一起降级。</li>
 * </ul>
 *
 * @author bebopze
 * @date 2027/01/01
 */
public final class OptionBtSignalShift {

    public static final int MAX_SHIFT_DAYS = 20;
    public static final String SCOPE_ALL = "ALL";
    public static final String SCOPE_TOP = "TOP";
    public static final String SCOPE_BOTTOM = "BOTTOM";


    private OptionBtSignalShift() {
    }


    /**
     * 按当前任务区间和起始状态提取规范化顶/底事件。
     *
     * <p>与执行引擎的信号触发规则一致：状态 1/3 的首次跃迁才产生事件；同一顶/底周期内
     * 的 1/2/1、3/4/3 抖动被状态标志去重。起始状态必须从当前任务第一天开始重置（与引擎
     * 原路径一致），不能拿全历史信号去重后的结果；否则从半途开始的任务会错误地抑制首日
     * 信号，导致 offset=0 的压力实验基线与原任务不一致。</p>
     */
    public static List<Signal> canonicalSignals(OptionBtData data) {
        List<Signal> out = new ArrayList<>();
        if (data == null || data.statusByDate == null || data.statusByDate.isEmpty()
                || data.calendar == null || data.calendar.isEmpty()) {
            return out;
        }

        LocalDate first = data.calendar.getFirst();
        int prevStatus = data.benchmark != null ? statusBefore(data, first) : 0;
        boolean bottomActive = false;
        boolean topActive = false;
        for (LocalDate date : data.calendar) {
            int status = statusAt(data, date);
            if (status == 1 && prevStatus != 1) {
                if (!bottomActive) {
                    Signal e = baseEvent(data, date, 1, prevStatus);
                    out.add(e);
                    bottomActive = true;
                    topActive = false;
                }
            } else if (status == 3 && prevStatus != 3) {
                if (!topActive) {
                    Signal e = baseEvent(data, date, 3, prevStatus);
                    out.add(e);
                    topActive = true;
                    bottomActive = false;
                }
            }
            prevStatus = status;
        }

        return out;
    }

    private static int statusAt(OptionBtData data, LocalDate date) {
        Map.Entry<LocalDate, Integer> e = data.statusByDate.floorEntry(date);
        return e == null || e.getValue() == null ? 0 : e.getValue();
    }

    private static int statusBefore(OptionBtData data, LocalDate date) {
        Map.Entry<LocalDate, Integer> e = data.statusByDate.lowerEntry(date);
        return e == null || e.getValue() == null ? 0 : e.getValue();
    }

    private static Signal baseEvent(OptionBtData data, LocalDate date, int type, int prevStatus) {
        Signal e = new Signal();
        Signal meta = data.signalMeta == null ? null : data.signalMeta.get(date);
        e.date = date;
        e.sourceDate = date;
        e.type = type;
        e.prevStatus = prevStatus;
        if (meta != null) {
            e.lowDay = meta.lowDay;
            e.highDay = meta.highDay;
            e.ma50Pct = meta.ma50Pct;
        }
        e.requestedOffsetDays = 0;
        e.appliedOffsetDays = 0;
        return e;
    }


    /**
     * 确定性偏移：作用域内事件统一偏移 {@code shiftDays} 个交易日。
     */
    public static Resolution applyDeterministic(OptionBtData data, String scope, int shiftDays) {
        String s = normalizeScope(scope);
        List<Signal> base = canonicalSignals(data);
        int[] requested = new int[base.size()];
        for (int i = 0; i < base.size(); i++) {
            requested[i] = includes(s, base.get(i).type) ? shiftDays : 0;
        }
        return apply(data, base, requested);
    }


    /**
     * 将一个已生成的偏移数组解析为回测引擎可消费的时间线。
     *
     * @param data      原始数据（只读）
     * @param base      规范化信号，按来源日期严格升序
     * @param requested 每个事件本轮的初始偏移（交易日，带符号）
     */
    public static Resolution apply(OptionBtData data, List<Signal> base, int[] requested) {
        Resolution r = new Resolution();
        if (data == null || data.calendar == null || data.calendar.isEmpty()) {
            r.timeline = new ArrayList<>();
            r.initialSignal = null;
            r.requestedOffsets = requested == null ? new int[0] : requested.clone();
            r.appliedOffsets = new int[0];
            return r;
        }

        if (base == null) base = Collections.emptyList();
        if (requested == null || requested.length != base.size()) {
            throw new IllegalArgumentException("requested offsets length != event count");
        }
        r.requestedOffsets = requested.clone();
        r.appliedOffsets = requested.clone();

        int n = base.size();
        if (n == 0) {
            r.timeline = new ArrayList<>();
            return r;
        }

        List<LocalDate> signalCalendar = new ArrayList<>(data.statusByDate.keySet());
        Map<LocalDate, Integer> signalIndex = new TreeMap<>();
        for (int i = 0; i < signalCalendar.size(); i++) signalIndex.put(signalCalendar.get(i), i);

        int[] sourceIdx = new int[n];
        for (int i = 0; i < n; i++) {
            LocalDate d = base.get(i).sourceDate == null ? base.get(i).date : base.get(i).sourceDate;
            Integer idx = signalIndex.get(d);
            if (idx == null) throw new IllegalStateException("信号不在信号交易日历中：" + d);
            sourceIdx[i] = idx;
        }

        // 局部冲突处理：对每一轮所有冲突对的参与者各降级一次；未参与者完全不动。
        int[] offsets = requested.clone();
        boolean[] conflict = new boolean[n];
        boolean anyConflict = true;
        while (anyConflict) {
            anyConflict = false;
            java.util.Arrays.fill(conflict, false);
            for (int i = 0; i + 1 < n; i++) {
                long left = (long) sourceIdx[i] + offsets[i];
                long right = (long) sourceIdx[i + 1] + offsets[i + 1];
                if (left >= right) {
                    conflict[i] = true;
                    conflict[i + 1] = true;
                    anyConflict = true;
                }
            }
            if (!anyConflict) break;
            boolean changed = false;
            for (int i = 0; i < n; i++) {
                if (conflict[i]) {
                    int before = offsets[i];
                    /**
                     * Java 整数除法向 0 截断：5/2=2、-5/2=-2，正好对应“向 0 取整”。
                     * 冲突双方各自的当前实际偏移都被减半；作用域外偏移为 0 不变。
                     */
                    offsets[i] = offsets[i] / 2;
                    if (offsets[i] != before) changed = true;
                }
            }
            if (!changed) {
                // 偏移都为 0 时原事件序列应当严格递增；若仍不满足，说明数据异常。
                throw new IllegalStateException("信号日期冲突无法通过减半消除");
            }
        }

        r.appliedOffsets = offsets.clone();
        int reduced = 0;
        for (int i = 0; i < n; i++) if (offsets[i] != requested[i]) reduced++;
        r.conflictReduced = reduced;

        LocalDate start = data.calendar.get(0);
        LocalDate end = data.calendar.get(data.calendar.size() - 1);
        int lastExecPos = -1;
        Signal initial = null;
        List<Signal> timeline = new ArrayList<>();

        for (int i = 0; i < n; i++) {
            Signal src = base.get(i);
            long effIdxLong = (long) sourceIdx[i] + offsets[i];
            if (effIdxLong >= signalCalendar.size()) {
                // 向后偏移越过了当前信号表末尾；晚于回测结束日，绝不当作开始日前事件。
                r.droppedAfterEnd++;
                continue;
            }
            if (effIdxLong < 0) {
                Signal e = copySignal(src);
                e.sourceDate = src.sourceDate == null ? src.date : src.sourceDate;
                e.requestedOffsetDays = requested[i];
                e.appliedOffsetDays = offsets[i];
                e.date = e.sourceDate;
                initial = e;
                r.preStartCount++;
                continue;
            }
            LocalDate targetDate = signalCalendar.get((int) effIdxLong);

            Signal e = copySignal(src);
            e.sourceDate = src.sourceDate == null ? src.date : src.sourceDate;
            e.type = src.type;
            e.prevStatus = src.prevStatus;
            e.requestedOffsetDays = requested[i];
            e.appliedOffsetDays = offsets[i];
            e.date = targetDate == null ? e.sourceDate : targetDate;

            boolean beforeStart = targetDate.isBefore(start);
            if (beforeStart) {
                initial = e;
                r.preStartCount++;
                continue;
            }
            if (targetDate.isAfter(end)) {
                r.droppedAfterEnd++;
                continue;
            }

            // 目标日期不是期权交易日历时，顺延到下一个实际交易日；区间内按顺序占用可用日期，
            // 避免两个事件被映射到同一天后丢失交替语义。
            int pos = lowerBound(data.calendar, targetDate);
            if (pos <= lastExecPos) pos = lastExecPos + 1;
            if (pos >= data.calendar.size() || data.calendar.get(pos).isAfter(end)) {
                r.droppedAfterEnd++;
                continue;
            }
            e.date = data.calendar.get(pos);
            lastExecPos = pos;
            timeline.add(e);
        }


        r.initialSignal = initial;
        r.timeline = timeline;
        r.executionCount = timeline.size();

        return r;
    }


    /**
     * 生成用于引擎的信号数据副本。
     */
    public static OptionBtData copyWithTimeline(OptionBtData source, Resolution resolution) {
        OptionBtData out = new OptionBtData();
        out.calendar = source.calendar;
        out.underlyings = source.underlyings;
        out.contracts = source.contracts;
        out.statusByDate = source.statusByDate;
        out.bullBearByDate = source.bullBearByDate;
        out.signalMeta = source.signalMeta;
        out.benchmark = source.benchmark;
        out.firstOptionDate = source.firstOptionDate;
        out.lastOptionDate = source.lastOptionDate;
        out.signalTimeline = resolution.timeline;
        out.initialSignal = resolution.initialSignal;
        return out;
    }


    public static String normalizeScope(String scope) {
        if (scope == null || scope.isBlank()) return SCOPE_ALL;
        String s = scope.trim().toUpperCase(Locale.ROOT);
        if (!SCOPE_ALL.equals(s) && !SCOPE_TOP.equals(s) && !SCOPE_BOTTOM.equals(s)) {
            throw new IllegalArgumentException("signalDateShiftScope 非法，仅支持 ALL/TOP/BOTTOM");
        }
        return s;
    }

    public static boolean includes(String scope, int signalType) {
        String s = normalizeScope(scope);
        if (SCOPE_ALL.equals(s)) return true;
        if (SCOPE_TOP.equals(s)) return signalType == 3;
        return signalType == 1;
    }


    private static Signal copySignal(Signal src) {
        Signal e = new Signal();
        e.date = src.date;
        e.sourceDate = src.sourceDate;
        e.type = src.type;
        e.prevStatus = src.prevStatus;
        e.lowDay = src.lowDay;
        e.highDay = src.highDay;
        e.ma50Pct = src.ma50Pct;
        e.cycleId = src.cycleId;
        e.requestedOffsetDays = src.requestedOffsetDays;
        e.appliedOffsetDays = src.appliedOffsetDays;
        return e;
    }

    private static int lowerBound(List<LocalDate> sorted, LocalDate target) {
        int lo = 0, hi = sorted.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sorted.get(mid).isBefore(target)) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }


    /**
     * 一次偏移解析的完整结果，除引擎时间线外也保留审计统计
     */
    public static final class Resolution {
        public List<Signal> timeline = new ArrayList<>();
        public Signal initialSignal;
        public int[] requestedOffsets = new int[0];
        public int[] appliedOffsets = new int[0];
        public int conflictReduced;
        public int droppedAfterEnd;
        public int preStartCount;
        public int executionCount;
    }


}