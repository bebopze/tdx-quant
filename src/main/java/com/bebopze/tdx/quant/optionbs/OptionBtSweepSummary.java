package com.bebopze.tdx.quant.optionbs;

/**
 * Sweep 每个候选的一行摘要（写 JSONL.GZ，不写 MySQL 明细）。
 * 不包含任何 equities / trades / positions / signals / closes 数组。
 */
public class OptionBtSweepSummary {

    public long candidateId;
    public String modeCode;
    public String configHash;
    /**
     * OK / ERROR
     */
    public String status;
    public String error;
    public long durationMs;
    public OptionBtSweepWindowMetrics full;
    public OptionBtSweepWindowMetrics wa;
    public OptionBtSweepWindowMetrics wb;

    public static OptionBtSweepSummary fromResult(long candidateId, String modeCode, String configHash,
                                                  OptionBtParams p, OptionBtModels.Result r) {
        OptionBtSweepSummary s = new OptionBtSweepSummary();
        s.candidateId = candidateId;
        s.modeCode = modeCode;
        s.configHash = configHash;
        s.status = "OK";
        s.durationMs = r.durationMs;
        s.full = OptionBtSweepWindowMetrics.fromResult(r);
        s.wa = OptionBtSweepWindowMetrics.of(r.equities, OptionBtSweepPlanner.WA_START, OptionBtSweepPlanner.WA_END, p.getRf(), p.isAnnualize365());
        s.wb = OptionBtSweepWindowMetrics.of(r.equities, OptionBtSweepPlanner.WB_START, OptionBtSweepPlanner.WB_END, p.getRf(), p.isAnnualize365());
        return s;
    }

    public static OptionBtSweepSummary error(long candidateId,
                                             String modeCode,
                                             String configHash,
                                             Throwable e,
                                             long durationMs) {
        OptionBtSweepSummary s = new OptionBtSweepSummary();
        s.candidateId = candidateId;
        s.modeCode = modeCode;
        s.configHash = configHash;
        s.status = "ERROR";
        String msg = e == null ? "unknown" : e.getClass().getSimpleName() + ": " + (e.getMessage() == null ? "" : e.getMessage());
        s.error = msg.length() > 500 ? msg.substring(0, 500) : msg;
        s.durationMs = durationMs;
        return s;
    }
}
