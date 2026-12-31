package com.bebopze.tdx.quant.common.domain.dto.obt;


/**
 * Sweep 批次状态（API 返回；仅摘要计数，无交易明细）
 */
public class OptionBsSweepStateDTO {

    public long id;
    public String sweepNo;
    public String sweepName;
    public String planCode;
    public String plannerVersion;
    public int status;
    public String statusName;
    public long totalCandidates;
    public long completedCandidates;
    public long failedCandidates;
    public int threadCount;
    public int chunkSize;
    public long chunksTotal;
    public long chunksCompleted;
    public String outputDir;
    public String dataVersion;
    public String engineVersion;
    public String baseHash;
    public String startedAt;
    public String finishedAt;
    public String error;
    public long elapsedMs;
    public boolean active;
}