package com.bebopze.tdx.quant.backtest.v1;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;


/**
 * 个股回测 V1 的一个执行批次（batchNo）汇总
 *
 * <p>V1 没有独立的 job 表，历史执行以 bt_task.batch_no 作为天然执行批次聚合</p>
 */
@Data
@Schema(name = "BtV1BatchDTO", description = "V1回测执行批次")
public class BtV1BatchDTO {

    private Integer batchNo;
    private Integer taskCount;
    private Integer successCount;
    private Integer runningCount;
    private Integer pendingUpdateCount;
    private Integer otherCount;
    /**
     * 完成度：status=2 与 status=3 的任务占全部任务的比例
     */
    private Integer progress;
    /**
     * RUNNING / SUCCESS / PENDING_UPDATE / INCOMPLETE
     */
    private String status;
    private String statusText;

    private Integer stockType;
    private String topBlockStrategy;
    private String buyStrategy;
    private String sellStrategy;
    private Integer failFastFlag;

    private LocalDate startDate;
    private LocalDate endDate;
    private LocalDateTime firstCreateTime;
    private LocalDateTime lastModifyTime;
    private Long durationMs;
    private BigDecimal bestFinalNav;
    private Long bestTaskId;
    private Integer favoriteCount;
}