package com.bebopze.tdx.quant.service.impl;

import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsSweepStateDTO;
import com.bebopze.tdx.quant.dal.mapper.BaseOptionMapper;
import com.bebopze.tdx.quant.dal.mapper.BaseOptionUnderlyingMapper;
import com.bebopze.tdx.quant.dal.mapper.QaMarketMidCycleMapper;
import com.bebopze.tdx.quant.optionbs.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * 期权BS回测 sweep 模式。
 *
 * 关键保证：
 * - 枚举固定基线/档位（OptionBtSweepPlanner）与用户确认的5,313,072标准网格；
 * - 每个候选只在内存中运行 OptionBtEngine（summaryOnly），写一行 JSONL.GZ 摘要；
 * - 严禁调用 OptionBtRepository.saveResult()，不创建普通 obt_task/成交/持仓/信号明细；
 * - 批次状态只写 obt_sweep_run；输出分片用 .tmp→原子改名，可按文件恢复。
 */
@Slf4j
@Service
public class OptionBtSweepService {


    public static final int CHUNK_SIZE = 1024;
    public static final int MAX_THREADS = 16;
    private static final long MIN_FREE_BYTES = 5L * 1024 * 1024 * 1024;


    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private QaMarketMidCycleMapper signalMapper;

    @Autowired
    private BaseOptionMapper optionMapper;

    @Autowired
    private BaseOptionUnderlyingMapper underlyingMapper;


    private final ObjectMapper json = new ObjectMapper();
    private final Map<Long, SweepJob> jobs = new ConcurrentHashMap<>();
    private final Object lifecycleLock = new Object();


    /**
     * 服务重启时，旧进程里 status=0/1 的批次必然已经不在运行；置为 5=interrupted，可显式 resume。
     */
    @PostConstruct
    public void markInterruptedOnStartup() {
        try {
            int n = jdbc.update("UPDATE obt_sweep_run SET status=5, finished_at=COALESCE(finished_at,NOW()), " +
                                        "error_msg=CONCAT(COALESCE(error_msg,''),' [interrupted by process restart]') WHERE status IN (0,1)");
            if (n > 0) log.warn("OptionBtSweep - {} 个遗留 RUNNING sweep 标记为 interrupted，可调用 resume", n);
        } catch (Exception e) {
            log.warn("OptionBtSweep - startup interrupted marking skipped: {}", e.toString());
        }
    }

    public OptionBsSweepStateDTO startFull(int threadCount) {
        synchronized (lifecycleLock) {
            for (SweepJob j : jobs.values()) {
                if (j.statusCode == 1 || j.statusCode == 0) {
                    throw new IllegalStateException("已有运行中的 sweep " + j.id + "，不允许并行再启动");
                }
            }
            int threads = normalizeThreads(threadCount);
            String sweepNo = "OBS" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now())
                    + "-" + UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT);
            Path root = Paths.get("data", "option-bs-sweeps").toAbsolutePath().normalize();
            Path outDir = root.resolve(sweepNo).normalize();
            try {
                Files.createDirectories(outDir.resolve("trials"));
                long free = Files.getFileStore(outDir).getUsableSpace();
                if (free < MIN_FREE_BYTES) {
                    throw new IllegalStateException("磁盘可用空间不足: " + free + " bytes (<" + MIN_FREE_BYTES + ")");
                }
            } catch (IOException e) {
                throw new IllegalStateException("无法创建 sweep 目录 " + outDir, e);
            }

            String baseHash = OptionBtSweepPlanner.configHash(OptionBtSweepPlanner.baseParams());
            String sweepName = "期权BS sweep full 5,313,072";
            jdbc.update("INSERT INTO obt_sweep_run(sweep_no,sweep_name,plan_code,planner_version,status,total_candidates," +
                                "thread_count,chunk_size,output_dir,data_version,engine_version,base_hash,started_at) " +
                                "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,NOW())",
                        sweepNo, sweepName, OptionBtSweepPlanner.PLAN_FULL, OptionBtSweepPlanner.PLANNER_VERSION, 1,
                        (int) OptionBtSweepPlanner.TOTAL_FULL, threads, CHUNK_SIZE, outDir.toString(),
                        "base_option", "OptionBsBacktest v1.0.0", baseHash);
            Long id = jdbc.queryForObject("SELECT id FROM obt_sweep_run WHERE sweep_no=?", Long.class, sweepNo);
            if (id == null) throw new IllegalStateException("sweep row insert failed");

            SweepJob job = new SweepJob(id, sweepNo, sweepName, OptionBtSweepPlanner.PLAN_FULL,
                                        (int) OptionBtSweepPlanner.TOTAL_FULL, CHUNK_SIZE, threads, outDir, baseHash);
            jobs.put(id, job);
            Thread t = new Thread(() -> execute(job), "option-bs-sweep-" + id + "-orchestrator");
            t.setDaemon(true);
            t.start();
            log.warn("OptionBtSweep - START id={} sweepNo={} total={} threads={} dir={}",
                     id, sweepNo, job.total, threads, outDir);
            return toState(job);
        }
    }

    public OptionBsSweepStateDTO state(long id) {
        SweepJob job = jobs.get(id);
        if (job != null) return toState(job);
        return loadState(id);
    }

    public OptionBsSweepStateDTO cancel(long id) {
        SweepJob job = jobs.get(id);
        if (job == null) throw new IllegalStateException("sweep 不在本进程运行: " + id);
        job.cancelRequested.set(true);
        return toState(job);
    }

    /**
     * 只允许恢复 interrupted(5) 或被用户取消(4)的批次；已在active的不重复启动。
     */
    public OptionBsSweepStateDTO resume(long id) {
        synchronized (lifecycleLock) {
            SweepJob active = jobs.get(id);
            if (active != null && (active.statusCode == 1 || active.statusCode == 0)) return toState(active);
            RunRow row = loadRow(id);
            if (row == null) throw new IllegalArgumentException("sweep不存在: " + id);
            if (row.status != 4 && row.status != 5)
                throw new IllegalStateException("仅 cancelled(4)/interrupted(5) 可恢复，当前=" + row.status);
            for (SweepJob j : jobs.values())
                if (j.statusCode == 1 || j.statusCode == 0)
                    throw new IllegalStateException("已有active sweep: " + j.id);
            Path out = Paths.get(row.outputDir);
            if (!Files.exists(out)) throw new IllegalStateException("输出目录不存在: " + out);
            SweepJob job = new SweepJob(id, row.sweepNo, row.sweepName, row.planCode, row.total, row.chunkSize,
                                        normalizeThreads(row.threadCount), out, row.baseHash);
            job.startedMs = row.startedMs > 0 ? row.startedMs : System.currentTimeMillis();
            jdbc.update("UPDATE obt_sweep_run SET status=1, finished_at=NULL, error_msg=NULL WHERE id=?", id);
            jobs.put(id, job);
            Thread t = new Thread(() -> execute(job), "option-bs-sweep-" + id + "-resume");
            t.setDaemon(true);
            t.start();
            log.warn("OptionBtSweep - RESUME id={} from={} threads={}", id, row.status, job.threads);
            return toState(job);
        }
    }

    // ---------------------------------------------------------------------------------------------

    private void execute(SweepJob job) {
        ExecutorService pool = null;
        try {
            Files.createDirectories(job.outputDir.resolve("trials"));
            writeManifest(job, "RUNNING");
            long[] existing = scanAndVerifyFiles(job, false); // graceful partial scan
            job.processed.set(existing[0]);
            job.failed.set(existing[1]);
            job.chunksDone.set((int) existing[2]);
            updateProgress(job);

            OptionBtParams loaderParams = OptionBtSweepPlanner.baseParams();
            long t0 = System.currentTimeMillis();
            OptionBtData data = new OptionBtDataLoader(signalMapper, optionMapper, underlyingMapper).load(loaderParams);
            if (data == null || data.calendar == null || data.calendar.isEmpty())
                throw new IllegalStateException("sweep data calendar为空");
            if (data.underlyings == null || data.underlyings.size() != 5) {
                throw new IllegalStateException("sweep data underlyings != 5: " + (data.underlyings == null ? 0 : data.underlyings.size()));
            }
            log.warn("OptionBtSweep - id={} data loaded {}ms underlyings={} contracts={} calendar={}",
                     job.id, System.currentTimeMillis() - t0, data.underlyings.size(),
                     data.contracts.values().stream().mapToInt(List::size).sum(), data.calendar.size());

            // contract selection depends only on the fixed baseline (not on the swept numerical thresholds).
            // Precompute once per date/side; each engine gets a copy and never mutates the cache.
            long tc = System.currentTimeMillis();
            OptionBtContractSelectionCache selectionCache = OptionBtContractSelectionCache.build(loaderParams, data);
            log.warn("OptionBtSweep - id={} contract selection cache built {}ms", job.id, System.currentTimeMillis() - tc);

            pool = Executors.newFixedThreadPool(job.threads, r -> {
                Thread t = new Thread(r, "option-bs-sweep-" + job.id + "-w");
                t.setDaemon(true);
                return t;
            });
            List<Future<?>> fs = new ArrayList<>();
            final OptionBtData shared = data;
            for (int i = 0; i < job.threads; i++) fs.add(pool.submit(() -> workerLoop(job, shared, selectionCache)));
            for (Future<?> f : fs) f.get();
            pool.shutdown();
            pool.awaitTermination(30, TimeUnit.SECONDS);

            if (job.error.get() != null) throw new RuntimeException(job.error.get());
            if (job.cancelRequested.get()) {
                finish(job, 4, "cancelled by user");
                return;
            }
            long[] counts = scanAndVerifyFiles(job, true);
            job.processed.set(counts[0]);
            job.failed.set(counts[1]);
            job.chunksDone.set((int) counts[2]);
            if (counts[0] != job.total)
                throw new IllegalStateException("sweep completed rows=" + counts[0] + " != " + job.total);
            if (counts[2] != job.chunks)
                throw new IllegalStateException("sweep chunks=" + counts[2] + " != " + job.chunks);
            finish(job, 2, null);
        } catch (Throwable t) {
            log.error("OptionBtSweep - FAILED id=" + job.id, t);
            if (pool != null) pool.shutdownNow();
            finish(job, 3, t.getClass().getSimpleName() + ": " + (t.getMessage() == null ? "" : t.getMessage()));
        }
    }

    private void workerLoop(SweepJob job, OptionBtData data, OptionBtContractSelectionCache selectionCache) {
        while (!job.cancelRequested.get()) {
            int ci = job.nextChunk.getAndIncrement();
            if (ci >= job.chunks) return;
            Path finalPath = partPath(job, ci);
            if (Files.exists(finalPath)) continue; // resume: already completed and counted by initial scan
            long from = (long) ci * job.chunkSize;
            long to = Math.min(job.total, from + job.chunkSize);
            try {
                // one retry for transient local IO; deterministic re-run is safe, temp file is replaced
                ChunkOutcome out = null;
                Exception last = null;
                for (int attempt = 1; attempt <= 2; attempt++) {
                    try {
                        out = writeChunk(job, data, selectionCache, ci, from, to);
                        break;
                    } catch (Exception e) {
                        last = e;
                        Files.deleteIfExists(partPath(job, ci).resolveSibling(partPath(job, ci).getFileName() + ".tmp"));
                        log.warn("OptionBtSweep - chunk {} attempt {} failed: {}", ci, attempt, e.toString());
                    }
                }
                if (out == null) throw last == null ? new IOException("chunk failed") : last;
                job.processed.addAndGet(out.rows);
                job.failed.addAndGet(out.errors);
                job.chunksDone.incrementAndGet();
                updateProgress(job);
                if (ci % 100 == 0) {
                    log.warn("OptionBtSweep - id={} progress {}/{} failed={} chunk={}", job.id, job.processed.get(), job.total, job.failed.get(), ci);
                }
                if (job.cancelRequested.get()) return;
            } catch (Throwable t) {
                job.error.compareAndSet(null, "chunk " + ci + ": " + t.getClass().getSimpleName() + ": " + t.getMessage());
                job.cancelRequested.set(true);
                return;
            }
        }
    }

    private ChunkOutcome writeChunk(SweepJob job, OptionBtData data, OptionBtContractSelectionCache selectionCache,
                                    int ci, long from, long to) throws Exception {
        Path finalPath = partPath(job, ci);
        Path tmp = finalPath.resolveSibling(finalPath.getFileName() + ".tmp");
        int rows = 0, errors = 0;
        try (GZIPOutputStream gz = new GZIPOutputStream(Files.newOutputStream(tmp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING));
             BufferedWriter w = new BufferedWriter(new OutputStreamWriter(gz, StandardCharsets.UTF_8), 256 * 1024)) {
            for (long id = from; id < to; id++) {
                String mode = OptionBtSweepPlanner.modeCodeFor(id);
                String hash = null;
                OptionBtSweepSummary s;
                long t = System.currentTimeMillis();
                try {
                    OptionBtParams p = OptionBtSweepPlanner.paramsFor(id);
                    hash = OptionBtSweepPlanner.configHash(p);
                    OptionBtModels.Result r = new OptionBtEngine(p, data, true, selectionCache).run();
                    s = OptionBtSweepSummary.fromResult(id, mode, hash, p, r);
                } catch (Exception e) {
                    if (hash == null) {
                        try {
                            hash = OptionBtSweepPlanner.configHash(OptionBtSweepPlanner.paramsFor(id));
                        } catch (Exception ignore) {
                        }
                    }
                    s = OptionBtSweepSummary.error(id, mode, hash, e, System.currentTimeMillis() - t);
                }
                if ("ERROR".equals(s.status)) errors++;
                w.write(json.writeValueAsString(s));
                w.write('\n');
                rows++;
            }
        }
        Files.move(tmp, finalPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        return new ChunkOutcome(rows, errors);
    }

    private Path partPath(SweepJob job, int ci) {
        return job.outputDir.resolve("trials").resolve(String.format(Locale.ROOT, "part-%05d.jsonl.gz", ci));
    }

    /**
     * 扫描分片；requireAll=true 时缺任何分片/行数不等于范围即失败。
     */
    private long[] scanAndVerifyFiles(SweepJob job, boolean requireAll) throws IOException {
        long rows = 0, errs = 0;
        int found = 0;
        for (int ci = 0; ci < job.chunks; ci++) {
            Path p = partPath(job, ci);
            if (!Files.exists(p)) {
                if (requireAll) throw new IOException("missing chunk " + ci);
                continue;
            }
            long expected = Math.min(job.total, (long) (ci + 1) * job.chunkSize) - (long) ci * job.chunkSize;
            long count = 0;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(p)), StandardCharsets.UTF_8), 256 * 1024)) {
                String line;
                while ((line = r.readLine()) != null) {
                    count++;
                    if (line.contains("\"status\":\"ERROR\"")) errs++;
                }
            }
            if (requireAll && count != expected)
                throw new IOException("chunk " + ci + " count=" + count + " != " + expected);
            rows += count;
            found++;
        }
        if (requireAll && rows != job.total) throw new IOException("summary rows=" + rows + " != " + job.total);
        return new long[]{rows, errs, found};
    }

    private void updateProgress(SweepJob job) {
        synchronized (job.dbLock) {
            try {
                jdbc.update("UPDATE obt_sweep_run SET completed_candidates=?, failed_candidates=?, updated_at=NOW() WHERE id=?",
                            (int) Math.min(Integer.MAX_VALUE, job.processed.get()), (int) Math.min(Integer.MAX_VALUE, job.failed.get()), job.id);
            } catch (Exception e) {
                log.warn("OptionBtSweep - progress update failed id={}: {}", job.id, e.toString());
            }
        }
    }

    private void finish(SweepJob job, int status, String error) {
        job.statusCode = status;
        job.finishedMs = System.currentTimeMillis();
        job.error.set(error);
        try {
            jdbc.update("UPDATE obt_sweep_run SET status=?, completed_candidates=?, failed_candidates=?, finished_at=NOW(), error_msg=? WHERE id=?",
                        status, (int) Math.min(Integer.MAX_VALUE, job.processed.get()), (int) Math.min(Integer.MAX_VALUE, job.failed.get()), error, job.id);
            writeManifest(job, statusName(status));
            log.warn("OptionBtSweep - FINISH id={} status={} processed={} failed={} elapsedMs={}",
                     job.id, statusName(status), job.processed.get(), job.failed.get(), job.finishedMs - job.startedMs);
        } catch (Exception e) {
            log.error("OptionBtSweep - finish persist failed id=" + job.id, e);
        }
    }

    private void writeManifest(SweepJob job, String status) {
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("schemaVersion", "optionbs-sweep-1");
            m.put("sweepId", job.id);
            m.put("sweepNo", job.sweepNo);
            m.put("planCode", "full");
            m.put("plannerVersion", OptionBtSweepPlanner.PLANNER_VERSION);
            m.put("dataVersion", "base_option");
            m.put("engineVersion", "OptionBsBacktest v1.0.0");
            m.put("startDate", OptionBtSweepPlanner.DATA_START.toString());
            m.put("endDate", OptionBtSweepPlanner.DATA_END.toString());
            m.put("totalCandidates", job.total);
            m.put("chunkSize", job.chunkSize);
            m.put("chunksTotal", job.chunks);
            m.put("completedCandidates", job.processed.get());
            m.put("failedCandidates", job.failed.get());
            m.put("status", status);
            m.put("baseHash", job.baseHash);
            m.put("updatedAt", LocalDateTime.now().toString());
            Path mf = job.outputDir.resolve("manifest.json");
            Path tmp = job.outputDir.resolve("manifest.json.tmp");
            Files.createDirectories(job.outputDir);
            Files.writeString(tmp, json.writerWithDefaultPrettyPrinter().writeValueAsString(m), StandardCharsets.UTF_8);
            Files.move(tmp, mf, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            log.warn("OptionBtSweep - manifest write failed: {}", e.toString());
        }
    }

    private int normalizeThreads(int t) {
        int def = Math.min(MAX_THREADS, Math.max(1, Runtime.getRuntime().availableProcessors()));
        if (t <= 0) t = def;
        return Math.max(1, Math.min(MAX_THREADS, t));
    }

    private String statusName(int s) {
        return switch (s) {
            case 0 -> "QUEUED";
            case 1 -> "RUNNING";
            case 2 -> "COMPLETED";
            case 3 -> "FAILED";
            case 4 -> "CANCELLED";
            case 5 -> "INTERRUPTED";
            default -> "UNKNOWN";
        };
    }

    private OptionBsSweepStateDTO toState(SweepJob j) {
        OptionBsSweepStateDTO d = new OptionBsSweepStateDTO();
        d.id = j.id;
        d.sweepNo = j.sweepNo;
        d.sweepName = j.sweepName;
        d.planCode = j.planCode;
        d.plannerVersion = OptionBtSweepPlanner.PLANNER_VERSION;
        d.status = j.statusCode;
        d.statusName = statusName(j.statusCode);
        d.totalCandidates = j.total;
        d.completedCandidates = j.processed.get();
        d.failedCandidates = j.failed.get();
        d.threadCount = j.threads;
        d.chunkSize = j.chunkSize;
        d.chunksTotal = j.chunks;
        d.chunksCompleted = j.chunksDone.get();
        d.outputDir = j.outputDir.toString();
        d.dataVersion = "base_option";
        d.engineVersion = "OptionBsBacktest v1.0.0";
        d.baseHash = j.baseHash;
        d.startedAt = fmtMs(j.startedMs);
        d.finishedAt = j.finishedMs > 0 ? fmtMs(j.finishedMs) : null;
        d.error = j.error.get();
        d.elapsedMs = (j.finishedMs > 0 ? j.finishedMs : System.currentTimeMillis()) - j.startedMs;
        d.active = j.statusCode == 1 || j.statusCode == 0;
        return d;
    }

    private String fmtMs(long ms) {
        return ms <= 0 ? null : LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private OptionBsSweepStateDTO loadState(long id) {
        RunRow r = loadRow(id);
        if (r == null) throw new IllegalArgumentException("sweep不存在: " + id);
        OptionBsSweepStateDTO d = new OptionBsSweepStateDTO();
        d.id = r.id;
        d.sweepNo = r.sweepNo;
        d.sweepName = r.sweepName;
        d.planCode = r.planCode;
        d.plannerVersion = r.plannerVersion;
        d.status = r.status;
        d.statusName = statusName(r.status);
        d.totalCandidates = r.total;
        d.completedCandidates = r.completed;
        d.failedCandidates = r.failed;
        d.threadCount = r.threadCount;
        d.chunkSize = r.chunkSize;
        d.chunksTotal = (r.total + r.chunkSize - 1L) / r.chunkSize;
        d.chunksCompleted = (r.completed + r.chunkSize - 1L) / r.chunkSize;
        d.outputDir = r.outputDir;
        d.dataVersion = r.dataVersion;
        d.engineVersion = r.engineVersion;
        d.baseHash = r.baseHash;
        d.startedAt = r.started;
        d.finishedAt = r.finished;
        d.error = r.error;
        d.elapsedMs = r.startedMs > 0 ? (r.finishedMs > 0 ? r.finishedMs : System.currentTimeMillis()) - r.startedMs : 0;
        d.active = false;
        return d;
    }

    private RunRow loadRow(long id) {
        List<RunRow> rows = jdbc.query("SELECT id,sweep_no,sweep_name,plan_code,planner_version,status,total_candidates," +
                                               "completed_candidates,failed_candidates,thread_count,chunk_size,output_dir,data_version,engine_version,base_hash," +
                                               "started_at,finished_at,error_msg FROM obt_sweep_run WHERE id=?", this::mapRow, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private RunRow mapRow(ResultSet rs, int n) throws SQLException {
        RunRow r = new RunRow();
        r.id = rs.getLong(1);
        r.sweepNo = rs.getString(2);
        r.sweepName = rs.getString(3);
        r.planCode = rs.getString(4);
        r.plannerVersion = rs.getString(5);
        r.status = rs.getInt(6);
        r.total = rs.getInt(7);
        r.completed = rs.getLong(8);
        r.failed = rs.getLong(9);
        r.threadCount = rs.getInt(10);
        r.chunkSize = rs.getInt(11);
        r.outputDir = rs.getString(12);
        r.dataVersion = rs.getString(13);
        r.engineVersion = rs.getString(14);
        r.baseHash = rs.getString(15);
        Timestamp st = rs.getTimestamp(16);
        Timestamp ft = rs.getTimestamp(17);
        r.started = st == null ? null : st.toLocalDateTime().toString();
        r.finished = ft == null ? null : ft.toLocalDateTime().toString();
        r.startedMs = st == null ? 0 : st.getTime();
        r.finishedMs = ft == null ? 0 : ft.getTime();
        r.error = rs.getString(18);
        return r;
    }

    private record ChunkOutcome(int rows, int errors) {
    }

    private static class RunRow {
        long id;
        String sweepNo, sweepName, planCode, plannerVersion;
        int status;
        int total;
        long completed, failed;
        int threadCount, chunkSize;
        String outputDir, dataVersion, engineVersion, baseHash;
        String started, finished;
        long startedMs, finishedMs;
        String error;
    }

    private static final class SweepJob {
        final long id;
        final String sweepNo, sweepName, planCode;
        final int total, chunkSize, threads, chunks;
        final Path outputDir;
        final String baseHash;
        final AtomicLong processed = new AtomicLong(), failed = new AtomicLong();
        final AtomicInteger nextChunk = new AtomicInteger(), chunksDone = new AtomicInteger();
        final AtomicBoolean cancelRequested = new AtomicBoolean();
        final java.util.concurrent.atomic.AtomicReference<String> error = new java.util.concurrent.atomic.AtomicReference<>();
        final Object dbLock = new Object();
        volatile int statusCode = 1;
        volatile long startedMs = System.currentTimeMillis(), finishedMs;

        SweepJob(long id,
                 String sweepNo,
                 String sweepName,
                 String planCode,
                 int total,
                 int chunkSize,
                 int threads,
                 Path outputDir,
                 String baseHash) {
            this.id = id;
            this.sweepNo = sweepNo;
            this.sweepName = sweepName;
            this.planCode = planCode;
            this.total = total;
            this.chunkSize = chunkSize;
            this.threads = threads;
            this.outputDir = outputDir;
            this.baseHash = baseHash;
            this.chunks = (total + chunkSize - 1) / chunkSize;
        }
    }
}
