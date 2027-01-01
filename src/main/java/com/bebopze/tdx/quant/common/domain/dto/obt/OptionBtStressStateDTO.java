package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.Map;


/**
 * 期权 BS 回测 - 信号日期稳健性压力测试状态/结果。
 */
@Data
@Schema(name = "OptionBtStressStateDTO", description = "期权BS回测-信号日期稳健性压力测试状态")
public class OptionBtStressStateDTO {


    public Long id;
    public String stressNo;
    public String stressName;
    public Long baseTaskId;
    public String baseTaskNo;
    public Integer status;
    public String statusName;
    public Integer totalTrials;
    public Integer completedTrials;
    public Integer failedTrials;
    public Integer threadCount;
    public String createdAt;
    public String startedAt;
    public String finishedAt;
    public Long elapsedMs;
    public String error;
    public Map<String, Object> config;
    public Map<String, Object> result;


}