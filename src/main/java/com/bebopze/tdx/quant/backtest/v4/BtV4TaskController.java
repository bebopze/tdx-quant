package com.bebopze.tdx.quant.backtest.v4;

import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


/**
 * 个股回测 V4 - 动量妖股策略。
 *
 * <p>结果任务写入现有 bt_task / bt_daily_return / bt_trade_record / bt_position_record，
 * 由现有 v2 结果列表与详情页展示。</p>
 *
 * @author: bebopze
 * @date: 2026/12/30
 */
@RestController
@RequestMapping("/api/backtest/v4")
@Tag(name = "回测V4-动量妖股", description = "动量股/妖股专用回测引擎")
public class BtV4TaskController {

    private final BtV4TaskService taskService;

    public BtV4TaskController(BtV4TaskService taskService) {
        this.taskService = taskService;
    }


    @PostMapping("/task/create")
    @Operation(summary = "创建动量妖股 v4 回测任务（异步）")
    public Result<BtTaskDO> create(@RequestBody BtV4CreateTaskRequest req) throws Exception {
        return Result.SUC(taskService.create(req));
    }


    @GetMapping("/task/{id}")
    @Operation(summary = "查询 v4 回测任务状态")
    public Result<BtTaskDO> get(@PathVariable long id) {
        return Result.SUC(taskService.get(id));
    }

}
