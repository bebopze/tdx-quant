package com.bebopze.tdx.quant.task.optiondaily;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.bebopze.tdx.quant.client.option.OptionApiException;
import com.bebopze.tdx.quant.client.option.OptionMarketDataAPI;
import com.bebopze.tdx.quant.common.config.OptionDailyUpdateProperties;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionDailyBarDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionDailyUpdateReportDTO;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 期权标准 ZIP 包：下载、原样保存、完整解压、清单校验、日线索引。
 *
 * <p>重要约束：接口返回的 ZIP 及包内每个文件必须原样保留，禁止转码/删改。
 * 日线和分钟 CSV 都完整落盘；日线额外建立 code -> CSV 索引供入库使用。</p>
 */
@Slf4j
public class OptionPackService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter RUN_FMT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private final OptionMarketDataAPI api;
    private final OptionDailyUpdateProperties props;
    private final Path archiveRoot;

    public OptionPackService(OptionMarketDataAPI api, OptionDailyUpdateProperties props) {
        this.api = api;
        this.props = props;
        this.archiveRoot = Path.of(props.getPack().getArchiveDir());
    }

    public PackResult fetch(String runId, Set<String> targetCodes, OptionDailyUpdateReportDTO report) {
        OptionDailyUpdateProperties.Pack cfg = props.getPack();
        if (cfg == null || !cfg.isEnabled()) {
            throw new PackException("PACK_DISABLED", false, "标准包未启用");
        }

        // 1、先看服务端就绪日期（禁止拿到缺当天数据的包）
        JSONObject status;
        try {
            status = api.packStatus();
        } catch (OptionApiException e) {
            throw new PackException(e.getErr(), e.retryable(), e.getMessage());
        }
        JSONObject optionStatus = path(status, "品类就绪", "期权", "1d");
        String readyText = optionStatus == null ? null : optionStatus.getString("已就绪至");
        boolean canPack = optionStatus == null || optionStatus.getBooleanValue("现在能打");
        LocalDate readyDate = parseDate(readyText);
        if (readyDate == null) {
            throw new PackException("NOT_READY", false, "标准包未返回期权 1d 已就绪日期");
        }
        if (!canPack) {
            throw new PackException("NOT_READY", false, "期权 1d 标准包当前不可打，已就绪至 " + readyDate);
        }

        int days = Math.max(1, Math.min(20, cfg.getLookbackTradingDays()));
        String recommended = optionStatus == null ? null : optionStatus.getString("推荐参数");
        String from = null, to = null;
        if (StringUtils.isNotBlank(recommended)) {
            for (String part : recommended.split("&")) {
                int p = part.indexOf('=');
                if (p <= 0) continue;
                String k = part.substring(0, p);
                String v = part.substring(p + 1);
                if ("from".equals(k)) from = v;
                if ("to".equals(k)) to = v;
            }
        }
        if (StringUtils.isBlank(from) || StringUtils.isBlank(to)) {
            from = readyDate.minusDays(days - 1L).toString();
            to = readyDate.toString();
        }
        JSONObject check;
        try {
            check = api.packCheck(cfg.getCat(), from, to);
        } catch (OptionApiException e) {
            if ("NOT_READY".equals(e.getErr()) || e.getStatus() == 409) {
                throw new PackException("NOT_READY", false, e.getMessage());
            }
            throw new PackException(e.getErr(), e.retryable(), e.getMessage());
        }
        if (check != null && check.getBooleanValue("可打包") == false) {
            throw new PackException("NOT_READY", false, "标准包预检不可打包：" + check.getString("错误"));
        }

        // 2、下载原始 ZIP（原始字节只落盘，不改写）
        OptionMarketDataAPI.RawResponse zipResp;
        try {
            zipResp = api.downloadPack(cfg.getCat(), from, to, cfg.getTimeoutSeconds());
        } catch (OptionApiException e) {
            throw new PackException(e.getErr(), e.retryable(), e.getMessage());
        }
        byte[] zipBytes = zipResp.getBody();
        if (zipBytes == null || zipBytes.length < 4
                || zipBytes[0] != 'P' || zipBytes[1] != 'K') {
            throw new PackException("PACK_INVALID", false, "返回内容不是 ZIP（缺少 PK 头）");
        }
        long maxBytes = Math.max(1, cfg.getMaxZipMb()) * 1024L * 1024L;
        if (zipBytes.length > maxBytes) {
            throw new PackException("PACK_TOO_LARGE", false, "ZIP 超过上限 " + cfg.getMaxZipMb() + "MB");
        }

        String safeRunId = runId == null || runId.isBlank()
                ? LocalDateTime.now(ZONE).format(RUN_FMT) : runId.replaceAll("[^A-Za-z0-9_.-]", "_");
        Path zipPath = archiveRoot.resolve(safeRunId + ".zip");
        Path extractDir = archiveRoot.resolve(safeRunId);
        try {
            Files.createDirectories(archiveRoot);
            Files.write(zipPath, zipBytes);
            Files.createDirectories(extractDir);
        } catch (IOException e) {
            throw new PackException("PACK_ARCHIVE_FAILED", true, "ZIP 落盘失败: " + e.getMessage());
        }

        PackResult result = new PackResult();
        result.setZipPath(zipPath);
        result.setExtractDir(extractDir);
        result.setZipBytes(zipBytes.length);
        result.setReadyDate(readyDate);
        result.setDays(days);
        String coverage = check == null ? null : check.getString("覆盖");
        result.setFrom(parseDate(from));
        result.setTo(parseDate(to));
        if (coverage != null && result.getFrom() == null) {
            String[] range = coverage.split("~");
            result.setFrom(parseDate(range[0]));
            result.setTo(parseDate(range.length > 1 ? range[1] : range[0]));
        }
        result.setDataFiles(0);
        result.setDayFiles(0);
        result.setMinuteFiles(0);
        result.setManifestFiles(0);

        // 3、原样解压全部条目（opt_day + opt_min + 清单/说明，全部不删改）
        Path tmp = null;
        try {
            tmp = Files.createTempFile("option-pack-", ".zip");
            Files.write(tmp, zipBytes);
            extractAll(tmp, extractDir, result);

            // 4、清单校验（如果提供）
            Path manifestPath = findEntry(extractDir, "00_清单.json");
            if (manifestPath != null) {
                validateManifest(manifestPath, result, cfg.isRequireManifest());
            } else if (cfg.isRequireManifest()) {
                throw new PackException("MANIFEST_MISSING", false, "ZIP 缺少 00_清单.json");
            }

            // 5、建立日线索引（只索引 opt_day，分钟 CSV 已完整保留，不解析入库）
            Path dayRoot = extractDir.resolve("opt_day");
            if (Files.isDirectory(dayRoot)) {
                try (var paths = Files.walk(dayRoot)) {
                    paths.filter(Files::isRegularFile)
                         .filter(p -> p.getFileName().toString().endsWith(".csv"))
                         .forEach(p -> {
                             String code = p.getFileName().toString();
                             code = code.substring(0, code.length() - 4);
                             if (targetCodes != null && !targetCodes.contains(code)) {
                                 return;
                             }
                             try {
                                 String csv = Files.readString(p, StandardCharsets.UTF_8);
                                 List<OptionDailyBarDTO> bars = com.bebopze.tdx.quant.common.convert.ConvertOptionDailyCsv.parse(csv);
                                 if (bars.isEmpty()) {
                                     return;
                                 }
                                 PackEntry e = new PackEntry();
                                 e.setCode(code);
                                 e.setCsv(csv);
                                 e.setBars(bars);
                                 e.setPath(p);
                                 e.setLastDate(bars.get(bars.size() - 1).getDate());
                                 result.getDayEntries().put(code, e);
                             } catch (Exception ex) {
                                 result.getInvalidDayFiles().add(code + ": " + ex.getMessage());
                             }
                         });
                }
            }
        } catch (PackException e) {
            throw e;
        } catch (Exception e) {
            throw new PackException("PACK_VALIDATE_FAILED", false, "标准包处理失败: " + e.getMessage());
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignore) {
                }
            }
        }

        result.setParsedDayFiles(result.getDayEntries().size());
        result.setManifestFiles(result.getDataFiles());
        result.setExtractDir(extractDir);
        if (report != null) {
            report.setPackUsed(true);
            report.setPackZipBytes(result.getZipBytes());
            report.setPackFiles(result.getDataFiles());
            report.setPackDayFiles(result.getDayFiles());
            report.setPackMinuteFiles(result.getMinuteFiles());
            report.setPackFrom(result.getFrom());
            report.setPackTo(result.getTo());
            report.setPackReadyDate(result.getReadyDate());
            report.setPackExtractDir(extractDir.toString());
        }
        log.info("期权标准包 - 下载/解压完成     >>>     zip : {} bytes , files : {} , day : {} , minute : {} , targets : {}",
                 result.getZipBytes(), result.getDataFiles(), result.getDayFiles(), result.getMinuteFiles(), result.getDayEntries().size());
        return result;
    }

    private void extractAll(Path zipPath, Path extractDir, PackResult result) throws IOException {
        Set<String> seen = new HashSet<>();
        int files = 0, day = 0, minute = 0;
        try (ZipFile zf = new ZipFile(zipPath.toFile(), StandardCharsets.UTF_8)) {
            var en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry entry = en.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName().replace('\\', '/');
                Path target = safeResolve(extractDir, name);
                if (target == null) {
                    throw new PackException("ZIP_PATH_TRAVERSAL", false, "非法 ZIP 路径: " + name);
                }
                if (!seen.add(name)) {
                    throw new PackException("ZIP_DUPLICATE", false, "ZIP 重复文件: " + name);
                }
                Files.createDirectories(target.getParent());
                try (InputStream in = zf.getInputStream(entry)) {
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
                files++;
                if (name.startsWith("opt_day/") && name.endsWith(".csv")) day++;
                if (name.startsWith("opt_min/") && name.endsWith(".csv")) minute++;
            }
        }
        result.setDataFiles(files);
        result.setDayFiles(day);
        result.setMinuteFiles(minute);
    }

    private void validateManifest(Path manifestPath, PackResult result, boolean required) throws IOException {
        JSONObject manifest = JSON.parseObject(Files.readString(manifestPath, StandardCharsets.UTF_8));
        if (manifest == null) {
            if (required) throw new PackException("MANIFEST_INVALID", false, "00_清单.json 无法解析");
            return;
        }
        JSONArray files = manifest.getJSONArray("文件");
        if (files == null) {
            if (required) throw new PackException("MANIFEST_INVALID", false, "00_清单.json 缺少[文件]");
            return;
        }
        int checked = 0;
        for (Object o : files) {
            JSONObject f = (JSONObject) o;
            String relative = f.getString("路径");
            if (StringUtils.isBlank(relative)) continue;
            Path p = safeResolve(result.getExtractDir(), relative);
            if (p == null || !Files.isRegularFile(p)) {
                result.getManifestErrors().add("missing: " + relative);
                continue;
            }
            long bytes = Files.size(p);
            Long expectBytes = f.getLong("字节");
            if (expectBytes != null && expectBytes != bytes) {
                result.getManifestErrors().add("size: " + relative + " expect=" + expectBytes + " actual=" + bytes);
                continue;
            }
            String expectMd5 = f.getString("md5");
            if (StringUtils.isNotBlank(expectMd5)) {
                String actual = md5(p);
                if (!expectMd5.equalsIgnoreCase(actual)) {
                    result.getManifestErrors().add("md5: " + relative);
                    continue;
                }
            }
            Integer expectRows = f.getInteger("行数");
            if (expectRows != null) {
                long actualRows = countDataRows(p);
                if (actualRows != expectRows) {
                    result.getManifestErrors().add("rows: " + relative + " expect=" + expectRows + " actual=" + actualRows);
                    continue;
                }
            }
            checked++;
        }
        result.setManifestChecked(checked);
        if (!result.getManifestErrors().isEmpty() && required) {
            throw new PackException("MANIFEST_MISMATCH", false,
                                    "清单校验失败 " + result.getManifestErrors().size() + " 项: "
                                            + result.getManifestErrors().get(0));
        }
    }

    private static long countDataRows(Path path) throws IOException {
        try (var lines = Files.lines(path, StandardCharsets.UTF_8)) {
            return lines.filter(StringUtils::isNotBlank).count() - 1;
        }
    }

    private static String md5(Path p) throws IOException {
        try (InputStream in = Files.newInputStream(p)) {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return HexFormat.of().formatHex(md.digest());
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    private static Path safeResolve(Path root, String name) {
        if (StringUtils.isBlank(name) || name.startsWith("/") || name.contains("..")) return null;
        Path p = root.resolve(name).normalize();
        return p.startsWith(root) ? p : null;
    }

    private static Path findEntry(Path root, String fileName) throws IOException {
        if (!Files.isDirectory(root)) return null;
        try (var paths = Files.walk(root)) {
            return paths.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().equals(fileName))
                        .findFirst().orElse(null);
        }
    }

    private static JSONObject path(JSONObject root, String... keys) {
        JSONObject cur = root;
        for (String k : keys) {
            if (cur == null) return null;
            cur = cur.getJSONObject(k);
        }
        return cur;
    }

    private static LocalDate parseDate(String s) {
        if (StringUtils.isBlank(s)) return null;
        try {
            return LocalDate.parse(s.trim().substring(0, Math.min(10, s.trim().length())));
        } catch (Exception e) {
            return null;
        }
    }

    @Data
    public static class PackResult {
        private Path zipPath;
        private Path extractDir;
        private long zipBytes;
        private LocalDate readyDate;
        private LocalDate from;
        private LocalDate to;
        private int days;
        private int dataFiles;
        private int dayFiles;
        private int parsedDayFiles;
        private int minuteFiles;
        private int manifestFiles;
        private int manifestChecked;
        private List<String> manifestErrors = new ArrayList<>();
        private List<String> invalidDayFiles = new ArrayList<>();
        private Map<String, PackEntry> dayEntries = new LinkedHashMap<>();
    }

    @Data
    public static class PackEntry {
        private String code;
        private String csv;
        private List<OptionDailyBarDTO> bars;
        private Path path;
        private LocalDate lastDate;
    }

    public static class PackException extends RuntimeException {
        private final String err;
        private final boolean retryable;

        public PackException(String err, boolean retryable, String message) {
            super(message);
            this.err = err;
            this.retryable = retryable;
        }

        public String getErr() {
            return err;
        }

        public boolean isRetryable() {
            return retryable;
        }
    }
}
