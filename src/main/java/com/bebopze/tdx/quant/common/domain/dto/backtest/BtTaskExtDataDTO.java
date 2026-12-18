package com.bebopze.tdx.quant.common.domain.dto.backtest;

import com.bebopze.tdx.quant.strategy.backtest.BacktestStrategy;
import lombok.Data;


/**
 * bt_task 表   ->   ext_data 字段
 *
 * @author: bebopze
 * @date: 2026/12/19
 */
@Data
public class BtTaskExtDataDTO {


    /**
     * 回测对照（可变参数）           =>     此字段：已彻底 废弃！  ->   backup 字段中 已包含 btCompareDTO
     */
    @Deprecated
    public BtCompareDTO btCompareDTO;


    /**
     * 回测 备份数据（bt_task  ->  备份/恢复）
     */
    public BacktestStrategy.Backup backup;


}