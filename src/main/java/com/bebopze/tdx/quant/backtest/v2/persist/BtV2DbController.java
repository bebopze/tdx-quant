package com.bebopze.tdx.quant.backtest.v2.persist;

import com.bebopze.tdx.quant.common.domain.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


/**
 * v2 - 回测库体量/归档辅助（只读）。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@RestController
@RequestMapping("/api/backtest/v2/db")
@Tag(name = "回测V2-DB", description = "批次体量 / 归档辅助（只读）")
public class BtV2DbController {


    @Autowired
    private javax.sql.DataSource dataSource;


    @Operation(summary = "批次体量", description = "按 batch_no 统计任务数 / 总天数 / v2 任务数 / 估算日收益行数")
    @GetMapping("/batches")
    public Result<List<Map<String, Object>>> batches() throws Exception {

        String sql = "SELECT batch_no,"
                + " COUNT(*) AS tasks,"
                + " SUM(COALESCE(total_days,0)) AS total_days,"
                + " SUM(CASE WHEN JSON_UNQUOTE(JSON_EXTRACT(ext_data, '$.legacyExtData.engineVersion')) = 'v2' THEN 1 ELSE 0 END) AS v2_tasks,"
                + " SUM(CASE WHEN status=2 THEN 1 ELSE 0 END) AS finished,"
                + " MIN(start_date) AS min_start, MAX(end_date) AS max_end"
                + " FROM bt_task GROUP BY batch_no ORDER BY batch_no DESC";

        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("batchNo", rs.getObject(1));
                m.put("tasks", rs.getLong(2));
                m.put("totalDays", rs.getLong(3));
                m.put("dailyReturnRows", rs.getLong(3));
                m.put("v2Tasks", rs.getLong(4));
                m.put("finished", rs.getLong(5));
                m.put("minStart", String.valueOf(rs.getObject(6)));
                m.put("maxEnd", String.valueOf(rs.getObject(7)));
                list.add(m);
            }
        }
        return Result.SUC(list);
    }


    @Operation(summary = "分片表体量", description = "bt_trade_record / bt_position_record 各分片行数（information_schema 估算）")
    @GetMapping("/shards")
    public Result<List<Map<String, Object>>> shards() throws Exception {

        String sql = "SELECT table_schema, table_name, table_rows,"
                + " ROUND((data_length + index_length) / 1024 / 1024, 2) AS mb"
                + " FROM information_schema.tables"
                + " WHERE table_schema IN ('tdx_bt_0','tdx_bt_1')"
                + " AND (table_name LIKE 'bt_trade_record\\_%' OR table_name LIKE 'bt_position_record\\_%')"
                + " ORDER BY table_schema, table_name";

        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection cn = dataSource.getConnection();
             PreparedStatement ps = cn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("db", rs.getString(1));
                m.put("table", rs.getString(2));
                m.put("rows", rs.getLong(3));
                m.put("mb", rs.getDouble(4));
                list.add(m);
            }
        }
        return Result.SUC(list);
    }

}
