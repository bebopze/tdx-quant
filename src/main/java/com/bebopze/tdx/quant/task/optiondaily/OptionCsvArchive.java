package com.bebopze.tdx.quant.task.optiondaily;

import com.bebopze.tdx.quant.common.config.OptionDailyUpdateProperties.CsvArchive;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * 期权日更 - CSV 增量归档
 *
 * <p>
 * 把每日行情 API 返回的 19 列 CSV，按既有交付格式增量写入：
 * </p>
 *
 * <pre>
 * docs/期权数据/期权日线/&lt;交易所&gt;/&lt;品种中文名(品种代码)&gt;/更新/&lt;合约码&gt;.csv
 * </pre>
 *
 * <p>
 * 规则：
 * <ul>
 *     <li>按「日期」增量合并：已有行原样保留、**只追加文件里没有的新日期**、整体升序；</li>
 *     <li>编码 UTF-8 带 BOM；换行沿用目录既有风格（上交所/深交所 CRLF，中金所 LF）；</li>
 *     <li>表头沿用既有文件；新文件使用标准 19 列表头；</li>
 *     <li>原子写（临时文件 + move），内容未变化则不落盘；</li>
 *     <li>找不到对应品种目录（新品种/未收录）时跳过，不臆造目录。</li>
 * </ul>
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Slf4j
public class OptionCsvArchive {


    public enum Result {
        WRITTEN,
        UNCHANGED,
        SKIPPED_NO_DIR,
        SKIPPED_INVALID,
        FAILED
    }


    /**
     * 19 列标准表头
     */
    public static final String HEADER = "日期,交易代码,行权价,期权简称,成交额,前结算价,开盘价,最高价,最低价,收盘价,结算价,成交量,持仓量,Delta,Gamma,Vega,Theta,Rho,隐含波动率";

    private static final Pattern VARIETY_TOKEN = Pattern.compile(".*\\(([^)]+)\\)\\s*$");
    private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9_-]+$");

    /**
     * 中金所品种代码 -> 标的代码
     */
    private static final Map<String, String> CFFEX_PRODUCT = Map.of(
            "IO", "IF300",
            "HO", "IH50",
            "MO", "IM1000"
    );


    private final Path baseDir;
    private final Set<String> exchanges;

    private volatile Map<String, Path> updateDirByKey;
    private final Map<Path, String> newlineCache = new ConcurrentHashMap<>();


    public OptionCsvArchive(CsvArchive config) {
        this.baseDir = Path.of(config.getBaseDir());
        this.exchanges = new HashSet<>(config.getExchanges());
    }


    /**
     * 增量归档单个合约
     *
     * @param exchange       交易所（上交所/深交所/中金所）
     * @param underlyingCode 标的代码（510300 / IF300 ...）
     * @param code           期权合约代码（= 取数代码）
     * @param csv            行情 API 返回的 19 列 CSV 原文
     */
    public synchronized Result write(String exchange, String underlyingCode, String code, String csv) {

        if (StringUtils.isAnyBlank(exchange, underlyingCode, code) || StringUtils.isBlank(csv)) {
            return Result.SKIPPED_INVALID;
        }
        if (!CODE.matcher(code).matches()) {
            log.warn("期权 CSV 归档 - 合约代码不合法，跳过: {}", code);
            return Result.SKIPPED_INVALID;
        }

        Path dir = resolveUpdateDir(exchange, underlyingCode);
        if (dir == null) {
            return Result.SKIPPED_NO_DIR;
        }

        Path target = dir.resolve(code + ".csv");

        try {
            Parsed vendor = parse(csv);
            if (vendor == null) {
                log.warn("期权 CSV 归档 - 行情 CSV 不是 19 列标准格式，跳过: {}", target);
                return Result.SKIPPED_INVALID;
            }

            byte[] oldBytes = Files.exists(target) ? Files.readAllBytes(target) : null;
            Parsed old = oldBytes == null ? null : parse(new String(oldBytes, StandardCharsets.UTF_8));
            if (oldBytes != null && old == null) {
                log.warn("期权 CSV 归档 - 既有文件格式异常，拒绝覆盖: {}", target);
                return Result.SKIPPED_INVALID;
            }

            String header = old != null ? old.header : vendor.header;
            String newline = old != null ? old.newline : detectNewline(dir, exchange);
            boolean trailing = old == null || old.trailing;

            TreeMap<LocalDate, String> byDate = new TreeMap<>();
            if (old != null) {
                putRows(byDate, old.rows);
            }
            // 增量：已有日期保持原样（交付文件即历史档案），只追加新日期
            for (String row : vendor.rows) {
                LocalDate date = date(row);
                if (date != null) {
                    byDate.putIfAbsent(date, row);
                }
            }

            if (byDate.isEmpty()) {
                return Result.UNCHANGED;
            }

            StringBuilder sb = new StringBuilder(header.length() + byDate.size() * 48);
            sb.append('\uFEFF').append(header);
            for (String row : byDate.values()) {
                sb.append(newline).append(row);
            }
            if (trailing) {
                sb.append(newline);
            }

            byte[] content = sb.toString().getBytes(StandardCharsets.UTF_8);
            if (oldBytes != null && Arrays.equals(oldBytes, content)) {
                return Result.UNCHANGED;
            }

            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, code + ".", ".tmp");
            try {
                Files.write(tmp, content);
                try {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }

            return Result.WRITTEN;

        } catch (Exception e) {
            log.warn("期权 CSV 归档失败     >>>     code : {} , target : {} , err : {}", code, target, e.getMessage());
            return Result.FAILED;
        }
    }


    // -----------------------------------------------------------------------------------------------------------------


    private Path resolveUpdateDir(String exchange, String underlyingCode) {
        Map<String, Path> map = updateDirByKey;
        if (map == null) {
            synchronized (this) {
                if (updateDirByKey == null) {
                    updateDirByKey = scan();
                }
                map = updateDirByKey;
            }
        }
        return map.get(exchange + "|" + underlyingCode);
    }


    /**
     * 扫描目录：<交易所>/<品种中文名(品种代码)>/更新
     */
    private Map<String, Path> scan() {

        Map<String, Path> map = new HashMap<>();
        if (!Files.isDirectory(baseDir)) {
            log.warn("期权 CSV 归档 - 根目录不存在，跳过归档: {}", baseDir.toAbsolutePath());
            return map;
        }

        try (DirectoryStream<Path> exchangeDirs = Files.newDirectoryStream(baseDir)) {
            for (Path exchangeDir : exchangeDirs) {
                if (!Files.isDirectory(exchangeDir)) {
                    continue;
                }
                String exchange = exchangeDir.getFileName().toString();
                if (!exchanges.contains(exchange)) {
                    continue;
                }

                try (DirectoryStream<Path> varieties = Files.newDirectoryStream(exchangeDir)) {
                    for (Path variety : varieties) {
                        if (!Files.isDirectory(variety)) {
                            continue;
                        }
                        String underlyingCode = underlyingCode(variety.getFileName().toString());
                        if (underlyingCode == null) {
                            continue;
                        }
                        Path update = variety.resolve("更新");
                        map.putIfAbsent(exchange + "|" + underlyingCode, update);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("期权 CSV 归档 - 目录扫描失败: {}", e.getMessage());
        }

        log.info("期权 CSV 归档 - 目录扫描完成     >>>     baseDir : {} , varieties : {}", baseDir.toAbsolutePath(), map.size());
        return map;
    }

    private static String underlyingCode(String varietyDirName) {
        Matcher m = VARIETY_TOKEN.matcher(varietyDirName);
        if (!m.matches()) {
            return null;
        }
        String token = m.group(1).trim();
        if (token.matches("\\d{6}")) {
            return token;
        }
        return CFFEX_PRODUCT.get(token.toUpperCase());
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 解析 CSV：表头 + 有效数据行（按日期），并识别换行风格
     */
    private static Parsed parse(String text) {
        if (StringUtils.isBlank(text)) {
            return null;
        }
        String content = text.startsWith("\uFEFF") ? text.substring(1) : text;

        String newline = content.contains("\r\n") ? "\r\n" : "\n";
        boolean trailing = content.endsWith("\n") || content.endsWith("\r");

        String[] lines = content.split("\r?\n", -1);
        String header = null;
        List<String> rows = new ArrayList<>();

        for (String line : lines) {
            String row = line == null ? "" : line.replace("\r", "");
            if (StringUtils.isBlank(row)) {
                continue;
            }
            if (header == null) {
                header = row;
                if (!header.contains("日期") || !header.contains("隐含波动率")) {
                    return null;
                }
                continue;
            }
            if (date(row) != null) {
                rows.add(row);
            }
        }

        if (header == null) {
            return null;
        }

        Parsed p = new Parsed();
        p.header = header;
        p.rows = rows;
        p.newline = newline;
        p.trailing = trailing;
        return p;
    }

    private static void putRows(TreeMap<LocalDate, String> map, List<String> rows) {
        if (rows == null) {
            return;
        }
        for (String row : rows) {
            LocalDate date = date(row);
            if (date != null) {
                map.put(date, row);
            }
        }
    }

    private static LocalDate date(String row) {
        int idx = row.indexOf(',');
        if (idx != 10) {
            return null;
        }
        try {
            return LocalDate.parse(row.substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }


    /**
     * 新文件换行风格：优先沿用同目录既有 CSV；否则按交易所约定（中金所 LF，其余 CRLF）
     */
    private String detectNewline(Path dir, String exchange) {
        String cached = newlineCache.get(dir);
        if (cached != null) {
            return cached;
        }

        String newline = "中金所".equals(exchange) ? "\n" : "\r\n";
        if (Files.isDirectory(dir)) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.csv")) {
                for (Path file : files) {
                    String detected = detectFileNewline(file);
                    if (detected != null) {
                        newline = detected;
                        break;
                    }
                }
            } catch (Exception ignore) {
                // 使用默认值
            }
        }

        newlineCache.put(dir, newline);
        return newline;
    }

    private static String detectFileNewline(Path file) {
        byte[] buf = new byte[8192];
        int n;
        try (InputStream in = Files.newInputStream(file)) {
            n = in.read(buf);
        } catch (IOException e) {
            return null;
        }
        for (int i = 0; i < n; i++) {
            if (buf[i] == '\n') {
                return i > 0 && buf[i - 1] == '\r' ? "\r\n" : "\n";
            }
        }
        return null;
    }


    // -----------------------------------------------------------------------------------------------------------------


    private static class Parsed {
        private String header;
        private List<String> rows;
        private String newline;
        private boolean trailing;
    }
}
