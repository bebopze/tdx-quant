package com.bebopze.tdx.quant.backtest.v3;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class BtV3JobDTO {
    private Long id;
    private String taskName;
    private String status;
    private String phase;
    private String datasetKey;
    private LocalDate startDate;
    private LocalDate endDate;
    private int chunkSize;
    private long totalCombos;
    private int totalChunks;
    private int completedChunks;
    private long completedCombos;
    private int threads;
    private int topN;
    private double pllPct;
    private int pllMode;
    private boolean pauseRequested;
    private LocalDateTime heartbeatAt;
    /** 当前应用进程是否存在该 job 的 worker。 */
    private boolean workerActive;
    /** RUNNING 但 worker 不在或心跳超时，说明状态可能已僵死。 */
    private boolean stale;
    private int currentChunk;
    private int currentDay;
    private String errorMessage;
    private String requestJson;
    private LocalDateTime createdAt;
    private LocalDateTime startedAt;
    private LocalDateTime pausedAt;
    private LocalDateTime finishedAt;
    private LocalDateTime updatedAt;
}
