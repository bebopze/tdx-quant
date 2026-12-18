package com.bebopze.tdx.quant.common.domain.dto.backtest;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.annotation.JSONField;
import com.bebopze.tdx.quant.strategy.backtest.BacktestStrategy;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.lang3.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;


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
    @JSONField(serialize = false)
    public BtCompareDTO btCompareDTO;


    /**
     * 回测 备份数据（bt_task  ->  备份/恢复）
     */
    public BacktestStrategy.Backup backup;


    /**
     * V2 / V3 等非 V1 引擎的 ext_data 元数据（engineVersion/jobId/comboId/...）
     */
    public Map<String, Object> legacyExtData;


    // -----------------------------------------------------------------------------------------------------------------


    public static BtTaskExtDataDTO build_btCompareDTO(BtCompareDTO btCompareDTO) {
        BacktestStrategy.Backup backup = new BacktestStrategy.Backup();
        backup.setBtCompareDTO(btCompareDTO);
        return build_backup(backup);
    }

    public static BtTaskExtDataDTO build_legacyExtData(Map<String, Object> legacyExtData) {
        BtTaskExtDataDTO dto = new BtTaskExtDataDTO();
        dto.setLegacyExtData(legacyExtData);
        return dto;
    }

    public static BtTaskExtDataDTO build_backup(BacktestStrategy.Backup backup) {
        BtTaskExtDataDTO dto = new BtTaskExtDataDTO();
        dto.setBackup(backup);
        return dto;
    }


    /**
     * 从旧版 ext_data 兼容解析
     *
     *
     * <p>支持三种历史格式：</p>
     * 1. 纯 BtCompareDTO（V1 旧数据） -> backup.btCompareDTO
     * 2. V2/V3 旧 {engineVersion,...} -> 顶层 legacyExtData
     * 3. 新 BtTaskExtDataDTO 格式 -> 原样返回
     */
    public static BtTaskExtDataDTO parse(String extData) {
        if (StringUtils.isBlank(extData)) {
            return null;
        }


        try {
            JSONObject root = JSON.parseObject(extData);
            if (root == null) {
                return null;
            }

            // 新格式：{backup:..., legacyExtData:...}
            if (root.containsKey("backup") || root.containsKey("btCompareDTO")
                    || root.containsKey("legacyExtData")) {
                BtTaskExtDataDTO dto = root.toJavaObject(BtTaskExtDataDTO.class);
                if (dto == null) {
                    dto = new BtTaskExtDataDTO();
                }
                if (dto.getBackup() == null && dto.getBtCompareDTO() != null) {
                    // 兼容历史上直接写到已废弃字段的数据
                    BacktestStrategy.Backup backup = new BacktestStrategy.Backup();
                    backup.setBtCompareDTO(dto.getBtCompareDTO());
                    dto.setBackup(backup);
                }
                // 兼容 2026-12-19 首次迁移时曾短暂放在 backup 下的旧位置
                JSONObject backupJson = root.getJSONObject("backup");
                if (backupJson != null) {
                    if (dto.getLegacyExtData() == null && backupJson.get("legacyExtData") != null) {
                        dto.setLegacyExtData(backupJson.getJSONObject("legacyExtData"));
                    }
                }
                return dto;
            }

            // V2 / V3 旧格式：保留原始 JSON 的所有元数据，不能强转 BtCompareDTO 丢失
            if (root.containsKey("engineVersion")) {
                BtTaskExtDataDTO dto = new BtTaskExtDataDTO();
                dto.setLegacyExtData(new LinkedHashMap<>(root));
                return dto;
            }

            // V1 旧格式：整个对象就是 BtCompareDTO
            BtCompareDTO btCompareDTO = root.toJavaObject(BtCompareDTO.class);
            BacktestStrategy.Backup backup = new BacktestStrategy.Backup();
            backup.setBtCompareDTO(btCompareDTO);
            BtTaskExtDataDTO dto = new BtTaskExtDataDTO();
            dto.setBackup(backup);
            return dto;
        } catch (Exception e) {
            // 展列表不能因为一条坏 ext_data 整体失败；返回 null，由调用方给空对象
            return null;
        }
    }

    /**
     * 给前端展示的“旧的扁平 ext_data JSON”：
     * btCompareDTO 的字段 + V2/V3 的 legacyExtData 字段
     */
    public JSONObject toExtDataJson() {
        JSONObject out = new JSONObject();

        // V2/V3 的 legacyExtData 是完整的旧扁平 extData，优先原样返回，避免混入默认 BtCompareDTO
        if (legacyExtData != null) {
            out.putAll(legacyExtData);
            return out;
        }
        if (backup != null && backup.getBtCompareDTO() != null) {
            JSONObject dto = JSON.parseObject(JSON.toJSONString(backup.getBtCompareDTO()));
            if (dto != null) {
                out.putAll(dto);
            }
            return out;
        }

        // 兼容极旧数据：已废弃的顶层 btCompareDTO
        if (btCompareDTO != null) {
            JSONObject dto = JSON.parseObject(JSON.toJSONString(btCompareDTO));
            if (dto != null) {
                out.putAll(dto);
            }
        }
        return out;
    }

    /**
     * 返回轻量的扁平 extDataJson（旧前端 extData 的语义），绝不返回完整 Backup JSON
     *
     * @param extData
     * @return
     */
    public static JSONObject toExtDataJson(String extData) {
        BtTaskExtDataDTO dto = parse(extData);
        return dto == null ? new JSONObject() : dto.toExtDataJson();
        // return JSON.parseObject(JSON.toJSONString(dto));
    }


}