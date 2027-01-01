package com.bebopze.tdx.quant.common.domain.dto.obt;

import com.alibaba.fastjson2.annotation.JSONField;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;


/**
 * 期权 BS 回测 - 信号日期稳健性压力测试请求。
 */
@Data
@Schema(name = "OptionBtStressRequest", description = "期权BS回测-信号日期稳健性压力测试")
public class OptionBtStressRequest {


    @Schema(description = "基准回测任务ID；实验将复用其策略参数，并把 signalDateShiftDays/Scope 重置为 0/ALL")
    private Long baseTaskId;

    @Schema(description = "测试模型：DETERMINISTIC（确定性全偏移网格）、GLOBAL（全局随机偏移）、PER_EVENT（逐事件独立随机偏移）")
    private List<String> models = new ArrayList<>(List.of("DETERMINISTIC", "GLOBAL", "PER_EVENT"));

    @Schema(description = "信号日期偏移作用域：ALL / TOP / BOTTOM")
    private List<String> scopes = new ArrayList<>(List.of("ALL", "TOP", "BOTTOM"));

    @Schema(description = "随机最大偏移 N（交易日）；建议 1,2,3,5,10,15,20")
    @JSONField(name = "nValues")
    private List<Integer> nValues = new ArrayList<>(List.of(1, 3, 5, 10, 20));

    @Schema(description = "随机误差分布：UNIFORM（均匀整数）、TRIANGULAR（三角整数）")
    private List<String> distributions = new ArrayList<>(List.of("UNIFORM", "TRIANGULAR"));

    @Schema(description = "每个随机组合的试验次数")
    private Integer trials = 100;

    @Schema(description = "随机种子")
    private Long seed = 20270101L;

    @Schema(description = "并行计算线程数")
    private Integer threads = 4;

    @Schema(description = "实验名称")
    private String stressName;
}