package com.bebopze.tdx.quant.backtest.v2.job;

import lombok.Data;

import java.time.LocalDateTime;


/**
 * 回测 V2 执行日志。
 */
@Data
public class BtV2JobLogDTO {

    private Long id;
    private Long jobId;
    private LocalDateTime logTime;
    private String level;
    private String phase;
    private String message;

}