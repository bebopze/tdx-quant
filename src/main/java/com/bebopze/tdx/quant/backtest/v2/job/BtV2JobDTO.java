package com.bebopze.tdx.quant.backtest.v2.job;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/** 回测 V2 执行任务。 */
@Data
@Schema(name = "BtV2JobDTO", description = "回测V2-执行任务")
public class BtV2JobDTO {
    private Long id;
    private String jobNo;
    private String taskName;
    private String status;
    private String phase;
    private Integer progress;
    private String datasetKey;
    private Integer totalCombos;
    private Integer processedCombos;
    private Integer batchNo;
    private String errorMsg;
    private String creator;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private Long durationMs;
    private LocalDateTime gmtCreate;
    private LocalDateTime gmtModify;
}
