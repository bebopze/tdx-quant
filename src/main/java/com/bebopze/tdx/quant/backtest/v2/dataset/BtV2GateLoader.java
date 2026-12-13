package com.bebopze.tdx.quant.backtest.v2.dataset;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.common.util.CompressUtil;
import com.bebopze.tdx.quant.service.impl.TopBlockServiceImpl.BlockTopInfoDTO;
import lombok.extern.slf4j.Slf4j;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.*;

import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.*;


/**
 * v2 每日门禁加载（纯 JDBC，Spring 与 CLI 共用）。
 *
 * <p>
 * 数据源与 v1 完全一致：
 * <ul>
 *     <li>{@code base_block.ext_data_his} → 板块 月多/预萌出/RPS红/SSF多/MA5空/SSF空/MA10空/MA20空；</li>
 *     <li>{@code base_block_rela_stock} + {@code base_block.code_path} → 个股所属板块（含 LV1/LV2 父板块，排除 type=4）；</li>
 *     <li>{@code qa_block_new_rela_stock_his}（block_new_id=21 涨停 / 22 跌停 / 1 百日新高）→ 板块涨停数/百日新高数；</li>
 *     <li>{@code qa_market_mid_cycle} → 大盘牛熊、中期顶底、仓位上限等。</li>
 * </ul>
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@Slf4j
public final class BtV2GateLoader {


    private BtV2GateLoader() {
    }


    public static BtV2Gates load(Connection cn,
                                 int[] ymd,
                                 BtV2Calendar calendar,
                                 String[] stockCodes) throws Exception {

        Map<Integer, Integer> dayOfYmd = new HashMap<>(ymd.length * 2);
        for (int i = 0; i < ymd.length; i++) {
            dayOfYmd.put(ymd[i], i);
        }

        // ------------------------------------------------------------------ 1、板块
        List<BtV2GateBuilder.BlockRow> blocks = loadBlocks(cn, dayOfYmd, ymd.length);
        log.info("BtV2 gates - blocks : {}", blocks.size());

        // ------------------------------------------------------------------ 2、成员
        Map<String, List<String>> stockToBlocks = loadMembership(cn, blocks);
        log.info("BtV2 gates - member stocks : {}", stockToBlocks.size());

        // ------------------------------------------------------------------ 3、qa 榜单
        Map<Integer, List<Map.Entry<String, Integer>>> ztList = new HashMap<>();
        Map<Integer, List<Map.Entry<String, Integer>>> dtList = new HashMap<>();
        Map<Integer, List<Map.Entry<String, Integer>>> highList = new HashMap<>();

        for (int i = 0; i < ymd.length; i++) {
            int y = ymd[i];
            LocalDate date = calendar.date(i);
            ztList.put(y, qaSizeList(cn, 21, date));
            dtList.put(y, qaSizeList(cn, 22, date));
            highList.put(y, qaSizeList(cn, 1, date));
        }
        log.info("BtV2 gates - qa loaded, days : {}", ymd.length);

        // ------------------------------------------------------------------ 4、大盘
        Map<Integer, BtV2GateBuilder.MarketRow> market = new HashMap<>();
        for (int i = 0; i < ymd.length; i++) {
            BtV2GateBuilder.MarketRow row = market(cn, calendar.date(i));
            if (row != null) {
                market.put(ymd[i], row);
            }
        }
        log.info("BtV2 gates - market loaded, days : {}", market.size());

        // ------------------------------------------------------------------ 5、构建
        return BtV2GateBuilder.build(ymd, stockCodes, blocks, stockToBlocks,
                                     ztList, dtList, highList, market);
    }


    // =================================================================================================================

    private static List<BtV2GateBuilder.BlockRow> loadBlocks(Connection cn,
                                                             Map<Integer, Integer> dayOfYmd,
                                                             int dayCount) throws Exception {
        List<BtV2GateBuilder.BlockRow> rows = new ArrayList<>(1024);

        // 注意：必须加载【全部】板块（含无 ext_data 的）——成员关系/父板块反推依赖 code_path，
        // 与 v1 InitDataServiceImpl.loadAllBlockRelaStock 一致；无 ext_data 的板块 flags 全 0（永不入 LV3）。
        String sql = "SELECT code, end_level, type, code_path, ext_data_his, ext_data_his_raw_len"
                + " FROM base_block ORDER BY id";

        ByteBuffer buf = BtV2Codec.newBuffer(RECORD_BYTES);

        try (PreparedStatement ps = cn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {
                String code = rs.getString(1);
                int endLevel = rs.getInt(2);
                int type = rs.getInt(3);
                String codePath = rs.getString(4);
                byte[] raw = CompressUtil.zstdDecompress(rs.getBytes(5), rs.getInt(6));
                if (raw == null || raw.length == 0) {
                    rows.add(new BtV2GateBuilder.BlockRow(code, endLevel, type, codePath, new short[dayCount]));
                    continue;
                }

                short[] flags = new short[dayCount];
                List<String> extRows = JSON.parseArray(new String(raw, StandardCharsets.UTF_8), String.class);
                for (String extRow : extRows) {
                    int ymdValue = BtV2Codec.parseYmd(extRow);
                    Integer d = dayOfYmd.get(ymdValue);
                    if (d == null) {
                        continue;
                    }

                    java.util.Arrays.fill(buf.array(), (byte) 0);
                    BtV2Codec.parseExt(extRow, buf, 0);

                    long f = buf.getLong(OFF_FLAGS);
                    short v = 0;
                    if (!Double.isNaN(buf.getDouble(OFF_RPS50))) {
                        v |= BtV2Gates.B_VALID;
                    }
                    if ((f & (1L << FLAG_MONTH_BULL)) != 0) {
                        v |= BtV2Gates.B_MONTH_BULL;
                    }
                    if ((f & (1L << FLAG_MA_PRE_EMERGE)) != 0) {
                        v |= BtV2Gates.B_MA_PRE_EMERGE;
                    }
                    if ((f & (1L << FLAG_RPS_RED)) != 0) {
                        v |= BtV2Gates.B_RPS_RED;
                    }
                    if ((f & (1L << FLAG_SSF_BULL)) != 0) {
                        v |= BtV2Gates.B_SSF_BULL;
                    }
                    if ((f & (1L << FLAG_MA5_BEAR)) != 0) {
                        v |= BtV2Gates.B_MA5_BEAR;
                    }
                    if ((f & (1L << FLAG_SSF_BEAR)) != 0) {
                        v |= BtV2Gates.B_SSF_BEAR;
                    }
                    if ((f & (1L << FLAG_MA10_BEAR)) != 0) {
                        v |= BtV2Gates.B_MA10_BEAR;
                    }
                    if ((f & (1L << FLAG_MA20_BEAR)) != 0) {
                        v |= BtV2Gates.B_MA20_BEAR;
                    }
                    flags[d] = v;
                }

                rows.add(new BtV2GateBuilder.BlockRow(code, endLevel, type, codePath, flags));
            }
        }

        return rows;
    }


    private static Map<String, List<String>> loadMembership(Connection cn,
                                                            List<BtV2GateBuilder.BlockRow> blocks) throws Exception {
        Map<String, BtV2GateBuilder.BlockRow> blockMap = new HashMap<>(blocks.size() * 2);
        for (BtV2GateBuilder.BlockRow b : blocks) {
            blockMap.put(b.code(), b);
        }

        Map<String, Set<String>> map = new HashMap<>(8192);

        String sql = "SELECT DISTINCT s.code AS stock_code, b.code AS block_code"
                + " FROM base_block_rela_stock r"
                + " LEFT JOIN base_stock s ON r.stock_id = s.id"
                + " LEFT JOIN base_block b ON r.block_id = b.id"
                + " WHERE s.code IS NOT NULL AND b.code IS NOT NULL";

        try (PreparedStatement ps = cn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String stockCode = rs.getString(1);
                String blockCode = rs.getString(2);

                BtV2GateBuilder.BlockRow b = blockMap.get(blockCode);
                if (b == null) {
                    continue;
                }

                map.computeIfAbsent(stockCode, k -> new HashSet<>()).add(blockCode);

                // 与 v1 InitDataServiceImpl.loadAllBlockRelaStock 一致：
                // 4-概念板块 → 不反推父板块；否则按 codePath 反推 LV1/LV2
                if (b.type() == 4) {
                    continue;
                }
                String codePath = b.codePath();
                if (codePath == null || codePath.isBlank()) {
                    continue;
                }
                String[] arr = codePath.split("-");
                for (int i = 0; i < arr.length - 1; i++) {
                    map.get(stockCode).add(arr[i]);
                }
            }
        }

        Map<String, List<String>> out = new HashMap<>(map.size() * 2);
        map.forEach((k, v) -> out.put(k, new ArrayList<>(v)));
        return out;
    }


    /**
     * 保持 qa JSON 顺序（gn 在前、pthy_lv3 在后）——v1 也是按该顺序 put 进 HashMap，顺序影响并列时的排序结果
     */
    private static List<Map.Entry<String, Integer>> qaSizeList(Connection cn, int blockNewId, LocalDate date)
            throws SQLException {
        String sql = "SELECT gn_result, pthy_lv3_result FROM qa_block_new_rela_stock_his"
                + " WHERE block_new_id = ? AND date = ?";

        List<Map.Entry<String, Integer>> list = new ArrayList<>();
        try (PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setInt(1, blockNewId);
            ps.setObject(2, date);

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return list;
                }
                addSizes(list, rs.getString(1));
                addSizes(list, rs.getString(2));
            }
        }
        return list;
    }


    private static void addSizes(List<Map.Entry<String, Integer>> out, String json) {
        if (json == null || json.isBlank()) {
            return;
        }
        List<BlockTopInfoDTO> list = JSON.parseArray(json, BlockTopInfoDTO.class);
        if (list == null) {
            return;
        }
        for (BlockTopInfoDTO dto : list) {
            if (dto != null && dto.getBlockCode() != null) {
                out.add(Map.entry(dto.getBlockCode(), dto.getSize()));
            }
        }
    }


    private static BtV2GateBuilder.MarketRow market(Connection cn, LocalDate date) throws SQLException {
        String sql = "SELECT market_bull_bear_status, market_mid_status, position_pct, ma50_pct,"
                + " market_low_day, stock_month_bull_pct, block_month_bull_pct, high_low_diff, right_sell_pct"
                + " FROM qa_market_mid_cycle WHERE date = ?";

        try (PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setObject(1, date);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new BtV2GateBuilder.MarketRow(
                        rs.getInt(1), rs.getInt(2), rs.getDouble(3), rs.getDouble(4),
                        rs.getInt(5), rs.getDouble(6), rs.getDouble(7), rs.getInt(8), rs.getDouble(9));
            }
        }
    }

}
