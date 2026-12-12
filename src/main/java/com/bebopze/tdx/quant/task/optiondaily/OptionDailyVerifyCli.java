package com.bebopze.tdx.quant.task.optiondaily;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.bebopze.tdx.quant.common.util.CompressUtil;
import com.bebopze.tdx.quant.common.util.PropsUtil;
import org.apache.commons.lang3.StringUtils;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


/**
 * 期权日更 - 数据完整性校验 CLI（测试/运维用，不启动 Spring）
 *
 * <pre>
 * # 1) 日更前：全表快照（code -> 元数据指纹 + K线日期集 + 内容 SHA256）
 * java -cp ... OptionDailyVerifyCli --snapshot=/tmp/option_pre.jsonl
 *
 * # 2) 日更后：严格校验（不丢行 / 不丢日期 / 元数据未变 / 新增合约要素完整）
 * java -cp ... OptionDailyVerifyCli --verify=/tmp/option_pre.jsonl --out=/tmp/option_verify.json
 * </pre>
 *
 * <p>退出码：0 = 全部通过；1 = 有违规项。</p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
public class OptionDailyVerifyCli {


    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static final String SQL = "SELECT code, symbol, name, call_put_type, strike_price, multiplier, "
            + "underlying_type, underlying_code, underlying_name, contract_month, start_date, end_date, "
            + "tdx_market_type, trade_date, open, high, low, close, volume, kline_his, kline_his_raw_len "
            + "FROM base_option ORDER BY code";


    public static void main(String[] args) throws Exception {

        String snapshotPath = arg(args, "--snapshot");
        String verifyPath = arg(args, "--verify");
        String outPath = arg(args, "--out");

        if (snapshotPath == null && verifyPath == null) {
            System.out.println("用法：OptionDailyVerifyCli --snapshot=file | --verify=file [--out=file]");
            System.exit(2);
        }

        Map<String, Object> report = new LinkedHashMap<>();

        if (snapshotPath != null) {
            int n = snapshot(Path.of(snapshotPath));
            report.put("mode", "SNAPSHOT");
            report.put("file", snapshotPath);
            report.put("rows", n);
            finish(report, outPath, true);
        }

        if (verifyPath != null) {
            Map<String, Object> result = verify(Path.of(verifyPath));
            report.putAll(result);
            boolean pass = Boolean.TRUE.equals(result.get("pass"));
            finish(report, outPath, pass);
        }
    }


    // -----------------------------------------------------------------------------------------------------------------


    private static int snapshot(Path file) throws Exception {

        Files.createDirectories(file.toAbsolutePath().getParent());
        int n = 0;

        try (Connection conn = conn();
             Statement stmt = conn.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
             BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {

            // MySQL Connector/J：逐行流式读取（避免 32k 个 mediumblob 全量进内存）
            stmt.setFetchSize(Integer.MIN_VALUE);

            try (ResultSet rs = stmt.executeQuery(SQL)) {
                while (rs.next()) {
                    JSONObject o = toSnapshot(rs);
                    writer.write(JSON.toJSONString(o));
                    writer.newLine();
                    n++;
                }
            }
        }

        System.out.println("snapshot rows = " + n + " -> " + file);
        return n;
    }


    private static Map<String, Object> verify(Path file) throws Exception {

        Map<String, String> snapDateFormat = new HashMap<>();
        Map<String, String> snapMetaHash = new HashMap<>();
        Map<String, String> snapSha = new HashMap<>();
        Map<String, Integer> snapSize = new HashMap<>();
        Map<String, String> snapMeta = new HashMap<>();

        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (StringUtils.isBlank(line)) {
                    continue;
                }
                JSONObject o = JSON.parseObject(line);
                String code = o.getString("code");
                snapDateFormat.put(code, o.getString("dates"));
                snapMetaHash.put(code, o.getString("metaHash"));
                snapSha.put(code, o.getString("sha"));
                snapSize.put(code, o.getInteger("size"));
                snapMeta.put(code, o.getString("meta"));
            }
        }

        LocalDate today = LocalDate.now(ZONE);
        LocalDate windowStart = today.minusDays(45);

        int rows = 0;
        int unchanged = 0;
        int changed = 0;
        int newCodes = 0;
        int missing = 0;
        int dateLost = 0;
        int metadataChanged = 0;
        int criticalNull = 0;
        int newCodeInvalid = 0;
        int addedOutsideWindow = 0;

        List<String> dateLostSamples = new ArrayList<>();
        List<String> metadataChangedSamples = new ArrayList<>();
        List<String> addedOutsideWindowSamples = new ArrayList<>();
        List<String> newCodeSamples = new ArrayList<>();
        List<String> missingSamples = new ArrayList<>();

        try (Connection conn = conn();
             Statement stmt = conn.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {

            stmt.setFetchSize(Integer.MIN_VALUE);

            try (ResultSet rs = stmt.executeQuery(SQL)) {
                while (rs.next()) {
                    rows++;
                    String code = rs.getString("code");

                    // NOT NULL 列（全表）
                    if (rs.getObject("call_put_type") == null || rs.getObject("strike_price") == null
                            || rs.getObject("multiplier") == null || rs.getObject("start_date") == null
                            || rs.getObject("end_date") == null || rs.getObject("tdx_market_type") == null) {
                        criticalNull++;
                    }

                    String kline = kline(rs);
                    String sha = sha256(kline);
                    String meta = meta(rs);
                    String metaHash = sha256(meta);
                    List<String> newDates = dates(kline);

                    String oldDates = snapDateFormat.remove(code);

                    if (oldDates == null) {
                        // 新补录合约
                        newCodes++;
                        if (newCodeSamples.size() < 10) {
                            newCodeSamples.add(code);
                        }
                        if (metaInvalid(rs) || newDates.isEmpty()) {
                            newCodeInvalid++;
                            continue;
                        }
                        continue;
                    }

                    // 1）元数据不得变化
                    if (!metaHash.equals(snapMetaHash.get(code))) {
                        metadataChanged++;
                        if (metadataChangedSamples.size() < 10) {
                            metadataChangedSamples.add(code + " : " + snapMeta.get(code) + " -> " + meta);
                        }
                    }

                    // 2）历史日期不得丢失（新日期集 ⊇ 旧日期集）
                    List<String> lost = lostDates(split(oldDates), newDates);
                    if (!lost.isEmpty()) {
                        dateLost++;
                        if (dateLostSamples.size() < 10) {
                            dateLostSamples.add(code + " lost=" + lost);
                        }
                    }

                    // 3）新增日期只应来自 20 交易日窗口
                    List<String> added = minus(newDates, split(oldDates));
                    for (String d : added) {
                        if (LocalDate.parse(d).isBefore(windowStart)) {
                            addedOutsideWindow++;
                            if (addedOutsideWindowSamples.size() < 10) {
                                addedOutsideWindowSamples.add(code + " added=" + d);
                            }
                        }
                    }

                    // 4）内容是否变更
                    if (sha.equals(snapSha.get(code))) {
                        unchanged++;
                    } else {
                        changed++;
                        // 变更的合约，K线原始长度不应缩短（同日覆盖后格式一致，允许 ±5% 抖动）
                        Integer oldSize = snapSize.get(code);
                        int newSize = kline == null ? 0 : kline.getBytes(StandardCharsets.UTF_8).length;
                        if (oldSize != null && oldSize > 0 && newSize < oldSize * 0.95) {
                            dateLost++;
                            if (dateLostSamples.size() < 10) {
                                dateLostSamples.add(code + " size shrink " + oldSize + " -> " + newSize);
                            }
                        }
                    }
                }
            }
        }

        missing = snapDateFormat.size();
        missingSamples.addAll(snapDateFormat.keySet().stream().limit(10).toList());

        boolean pass = missing == 0 && dateLost == 0 && metadataChanged == 0
                && criticalNull == 0 && newCodeInvalid == 0 && addedOutsideWindow == 0;

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("mode", "VERIFY");
        r.put("snapshotFile", file.toString());
        r.put("pass", pass);
        r.put("rows", rows);
        r.put("unchanged", unchanged);
        r.put("changed", changed);
        r.put("newCodes", newCodes);
        r.put("missingCodes", missing);
        r.put("dateLost", dateLost);
        r.put("metadataChanged", metadataChanged);
        r.put("criticalNull", criticalNull);
        r.put("newCodeInvalid", newCodeInvalid);
        r.put("addedOutsideWindow", addedOutsideWindow);
        r.put("samples", Map.of(
                "missing", missingSamples,
                "dateLost", dateLostSamples,
                "metadataChanged", metadataChangedSamples,
                "addedOutsideWindow", addedOutsideWindowSamples,
                "newCodes", newCodeSamples
        ));

        System.out.println(JSON.toJSONString(r, com.alibaba.fastjson2.JSONWriter.Feature.PrettyFormat));
        return r;
    }


    // -----------------------------------------------------------------------------------------------------------------


    private static JSONObject toSnapshot(ResultSet rs) throws Exception {
        JSONObject o = new JSONObject();
        o.put("code", rs.getString("code"));
        o.put("metaHash", sha256(meta(rs)));
        o.put("meta", meta(rs));
        String kline = kline(rs);
        o.put("sha", sha256(kline));
        o.put("size", rs.getObject("kline_his_raw_len"));
        o.put("dates", String.join(",", dates(kline)));
        return o;
    }

    private static String kline(ResultSet rs) throws Exception {
        Object len = rs.getObject("kline_his_raw_len");
        return kline(rs.getBytes("kline_his"), len == null ? null : ((Number) len).intValue());
    }

    private static String kline(byte[] blob, Integer rawLen) {
        if (blob == null || blob.length == 0) {
            return null;
        }
        byte[] raw = CompressUtil.zstdDecompress(blob, rawLen);
        return raw == null ? null : new String(raw, StandardCharsets.UTF_8);
    }

    private static List<String> dates(String kline) {
        if (StringUtils.isBlank(kline)) {
            return List.of();
        }
        try {
            List<String> rows = JSON.parseArray(kline, String.class);
            List<String> dates = new ArrayList<>(rows.size());
            for (String row : rows) {
                if (row != null && row.length() >= 10) {
                    dates.add(row.substring(0, 10));
                }
            }
            return dates;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String meta(ResultSet rs) throws Exception {
        return String.join("|",
                           nvl(rs.getString("symbol")),
                           nvl(rs.getString("name")),
                           nvl(rs.getString("call_put_type")),
                           plain((BigDecimal) rs.getObject("strike_price")),
                           nvl(rs.getObject("multiplier")),
                           nvl(rs.getObject("underlying_type")),
                           nvl(rs.getString("underlying_code")),
                           nvl(rs.getString("underlying_name")),
                           nvl(rs.getObject("contract_month")),
                           nvl(rs.getDate("start_date")),
                           nvl(rs.getDate("end_date")),
                           nvl(rs.getObject("tdx_market_type")));
    }

    private static boolean metaInvalid(ResultSet rs) throws Exception {
        return rs.getObject("call_put_type") == null || rs.getObject("strike_price") == null
                || rs.getObject("multiplier") == null || rs.getObject("start_date") == null
                || rs.getObject("end_date") == null || rs.getObject("tdx_market_type") == null
                || rs.getString("underlying_code") == null || rs.getObject("contract_month") == null;
    }

    private static String nvl(Object val) {
        if (val == null) {
            return "";
        }
        if (val instanceof Date d) {
            return d.toLocalDate().toString();
        }
        return val.toString();
    }

    private static String plain(BigDecimal val) {
        return val == null ? "" : val.stripTrailingZeros().toPlainString();
    }

    private static List<String> split(String joined) {
        if (StringUtils.isBlank(joined)) {
            return List.of();
        }
        return List.of(joined.split(","));
    }

    private static List<String> lostDates(List<String> oldDates, List<String> newDates) {
        if (oldDates.isEmpty()) {
            return List.of();
        }
        java.util.Set<String> set = new java.util.HashSet<>(newDates);
        List<String> lost = new ArrayList<>();
        for (String d : oldDates) {
            if (!set.contains(d)) {
                lost.add(d);
            }
        }
        return lost;
    }

    private static List<String> minus(List<String> a, List<String> b) {
        java.util.Set<String> set = new java.util.HashSet<>(b);
        List<String> res = new ArrayList<>();
        for (String x : a) {
            if (!set.contains(x)) {
                res.add(x);
            }
        }
        return res;
    }

    private static String sha256(String val) {
        if (val == null) {
            return "";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(val.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return "";
        }
    }


    private static Connection conn() throws Exception {
        return DriverManager.getConnection(PropsUtil.DATA_SOURCE_URL, PropsUtil.DATA_SOURCE_USERNAME, PropsUtil.DATA_SOURCE_PASSWORD);
    }

    private static String arg(String[] args, String name) {
        String prefix = name + "=";
        for (String a : args) {
            if (a.startsWith(prefix)) {
                return a.substring(prefix.length());
            }
        }
        return null;
    }

    private static void finish(Map<String, Object> report, String outPath, boolean pass) throws IOException {
        report.put("time", LocalDate.now(ZONE) + " " + java.time.LocalTime.now(ZONE).withNano(0));
        if (outPath != null) {
            Path p = Path.of(outPath);
            Files.createDirectories(p.toAbsolutePath().getParent());
            Files.writeString(p, JSON.toJSONString(report, com.alibaba.fastjson2.JSONWriter.Feature.PrettyFormat),
                              StandardCharsets.UTF_8);
            System.out.println("report -> " + outPath);
        }
        if (!pass) {
            System.exit(1);
        }
    }
}
