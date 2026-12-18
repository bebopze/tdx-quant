package com.bebopze.tdx.quant.common.domain.dto.backtest;

import com.bebopze.tdx.quant.strategy.backtest.BacktestStrategy;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;


/**
 * bt_task 表   ->   ext_data 字段
 *
 * @author: bebopze
 * @date: 2026/12/19
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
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


    // -----------------------------------------------------------------------------------------------------------------


    public static BtTaskExtDataDTO build_btCompareDTO(BtCompareDTO btCompareDTO) {
        BtTaskExtDataDTO dto = new BtTaskExtDataDTO();
        dto.setBtCompareDTO(btCompareDTO);
        return dto;
    }

    public static BtTaskExtDataDTO build_backup(BacktestStrategy.Backup backup) {
        BtTaskExtDataDTO dto = new BtTaskExtDataDTO();
        dto.setBackup(backup);
        return dto;
    }


}