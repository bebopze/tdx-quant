package com.bebopze.tdx.quant.backtest.v3;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class BtV3ChunkDTO {
    private long jobId;
    private int chunkId;
    private int comboStart;
    private int comboEnd;
    private String status;
    private int processedCombos;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private String errorMessage;
}
