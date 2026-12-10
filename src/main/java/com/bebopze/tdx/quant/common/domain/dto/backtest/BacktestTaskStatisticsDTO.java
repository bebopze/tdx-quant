package com.bebopze.tdx.quant.common.domain.dto.backtest;

import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;


/**
 * 回测任务批次统计结果
 *
 * @author bebopze
 * @since 2026/12/8
 */
@Data
@Schema(name = "BacktestTaskStatisticsDTO", description = "回测任务批次统计结果")
public class BacktestTaskStatisticsDTO {

    @Schema(description = "任务ID过滤")
    private Long taskId;

    @Schema(description = "批次号过滤")
    private List<Integer> batchNoList = new ArrayList<>();

    @Schema(description = "收藏过滤")
    private Integer favoriteFlag;

    @Schema(description = "创建时间起")
    private LocalDateTime startCreateTime;

    @Schema(description = "创建时间止")
    private LocalDateTime endCreateTime;

    @Schema(description = "匹配任务总数")
    private int matchedCount;

    @Schema(description = "TOP-N")
    private int topN;

    @Schema(description = "实际参与因子统计的任务数")
    private int sampledCount;

    @Schema(description = "排序字段")
    private String sortBy;

    @Schema(description = "排序方向：asc / desc")
    private String sortDir;

    @Schema(description = "TOP-N汇总指标")
    private BacktestStatisticsSummaryDTO summary;

    @Schema(description = "TOP-N任务列表")
    private List<BtTaskDO> tasks = new ArrayList<>();

    @Schema(description = "B策略因子频率排行")
    private List<BacktestFactorStatDTO> factorStats = new ArrayList<>();

}