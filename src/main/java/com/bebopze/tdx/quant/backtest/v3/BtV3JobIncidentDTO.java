package com.bebopze.tdx.quant.backtest.v3;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class BtV3JobIncidentDTO {
    private long id;
    private long jobId;
    /** INTERRUPTED / PAUSED / FAILED */
    private String type;
    private String typeLabel;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private LocalDateTime resolvedAt;
    private Long durationMs;
    private String reason;
    private String detail;
}
