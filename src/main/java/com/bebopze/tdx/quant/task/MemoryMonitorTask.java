package com.bebopze.tdx.quant.task;

import com.bebopze.tdx.quant.common.config.ThreadPoolRegistry;
import com.bebopze.tdx.quant.common.config.anno.DistributedLock;
import com.bebopze.tdx.quant.common.config.anno.TotalTime;
import com.sun.management.OperatingSystemMXBean;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.hardware.GlobalMemory;
import oshi.software.os.OSProcess;
import oshi.software.os.OperatingSystem;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;


/**
 * 内存监控 -> GC（重启）
 *
 * @author: bebopze
 * @date: 2026/11/20
 */
@Slf4j
@Service
public class MemoryMonitorTask {


    /**
     * 复用 SystemInfo 实例可优化缓存和性能
     */
    private static final SystemInfo systemInfo = new SystemInfo();

    /**
     * 重启冷却窗口：防止 OS 内存持续高于阈值时，每 5 分钟无限重启。
     */
    private static final long RESTART_COOLDOWN_MS = 30 * 60 * 1000L;

    /**
     * 防止 restart.sh 尚未退出时，定时任务重复拉起第二组重启脚本。
     */
    private final AtomicBoolean restartInProgress = new AtomicBoolean(false);


    @Resource(name = "taskExecutor")
    private ThreadPoolTaskExecutor taskExecutor;


    /**
     * 每 5 分钟执行一次
     *
     *
     * 内存监控 -> GC（重启）
     */
    @TotalTime
    @DistributedLock
    @Scheduled(cron = "0 */5 * * * *")
    public void memMonitorAndGc() {
        try {
            doMonitorGc(false);
        } catch (Exception e) {
            // 监控任务自身异常不应导致调度中断
            log.error("MemoryMonitorTask - error", e);
        }
    }


    /**
     * 监控并执行 GC（重启）
     *
     * @param forceGc 是否强制执行 GC（重启）
     */
    public void doMonitorGc(boolean forceGc) {


        // ---------- 1.1 采集 系统 CPU使用率 ----------
        CentralProcessor processor = systemInfo.getHardware().getProcessor();
        // 采集 1 秒内的 CPU 负载（会阻塞 1 秒，可接受）
        double os__cpuLoad = processor.getSystemCpuLoad(1000L) * 100;


        // ---------- 1.2 采集 Java CPU使用率 ----------
        OperatingSystemMXBean osBean = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        // Java进程 CPU 负载
        double java__cpuLoad = osBean.getProcessCpuLoad() * 100;
        //     系统 CPU 负载
        double os__cpuLoad_2 = osBean.getCpuLoad() * 100;


        // ---------- 2.1 采集 系统 内存使用率 ----------
        GlobalMemory memory = systemInfo.getHardware().getMemory();
        long totalMemory = memory.getTotal();
        long availableMemory = memory.getAvailable();
        double os__memUsePct = (double) (totalMemory - availableMemory) / totalMemory * 100;


        // ---------- 2.2 采集 Java（tdx-quant） 堆内存使用率 ----------
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();

        long heapUsed = heap.getUsed();             // 已用堆，单位字节
        long heapCommitted = heap.getCommitted();   // 已提交堆（AlwaysPreTouch 后通常接近最大堆）
        long heapMax = heap.getMax();               // 堆上限，单位字节

        // heapMax > 0` 用于处理堆上限未定义的情况，此时 getMax() 返回 -1
        double heapUsedPct = heapMax > 0 ? (double) heapUsed / heapMax * 100 : (double) heapUsed / totalMemory * 100;

        // Activity Monitor 的「内存」列是进程驻留内存（RSS），不是 JVM 已用堆。
        // 这里补充 RSS，避免把「已用堆 4.81 GB」误读成「Java 进程只占 4.81 GB」。
        long processRss = 0;
        long processFootprint = 0;
        try {
            OperatingSystem os = systemInfo.getOperatingSystem();
            OSProcess self = os.getProcess(os.getProcessId());
            if (self != null) {
                // getResidentMemory(): 传统 RSS
                // getPrivateResidentMemory(): macOS Activity Monitor / Windows Task Manager 的 private footprint
                processRss = self.getResidentMemory();
                processFootprint = self.getPrivateResidentMemory();
            }
        } catch (Exception e) {
            log.warn("[MemoryGuard] 获取进程内存失败: {}", e.getMessage());
        }
        double processRssPct = totalMemory > 0 ? (double) processRss / totalMemory * 100 : 0;
        double processFootprintPct = totalMemory > 0 ? (double) processFootprint / totalMemory * 100 : 0;

        MemoryUsage nonHeap = ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage();
        long nonHeapUsed = nonHeap.getUsed();


        // ---------- 3. 判断是否有 "Java 任务" 在执行 ----------
        boolean javaTaskBusy = isJavaTaskBusy();


        // ---------- 4. 获取正在运行的 Java 进程详情 ----------
        List<String> javaProcesses = listRunningJavaProcesses();


        // ---------- 5. 打印详情（可根据需要改为日志） ----------
        String memInfo = String.format("""
                                               [MemoryGuard] 系统CPU: %.2f%% | Java CPU: %.2f%% | OS内存: %.2f%% (%.2f GB / %.2f GB)
                                               Java进程PrivateFootprint: %.2f GB (%.2f%% of OS, Activity Monitor 口径) | Java进程RSS: %.2f GB (%.2f%%)
                                               Java堆: 已用 %.2f GB / 已提交 %.2f GB / 最大 %.2f GB (%.2f%%) | 非堆: %.2f GB
                                               Java任务繁忙: %s | 运行中的 Java 进程: %s
                                               """,

                                       os__cpuLoad,
                                       java__cpuLoad,

                                       os__memUsePct,
                                       (double) (totalMemory - availableMemory) / 1024 / 1024 / 1024,
                                       (double) totalMemory / 1024 / 1024 / 1024,

                                       (double) processFootprint / 1024 / 1024 / 1024,
                                       processFootprintPct,
                                       (double) processRss / 1024 / 1024 / 1024,
                                       processRssPct,
                                       (double) heapUsed / 1024 / 1024 / 1024,
                                       (double) heapCommitted / 1024 / 1024 / 1024,
                                       (double) heapMax / 1024 / 1024 / 1024,
                                       heapUsedPct,
                                       (double) nonHeapUsed / 1024 / 1024 / 1024,

                                       javaTaskBusy,
                                       javaProcesses
        );
        log.info(memInfo);


        // ---------- 6. 核心判断与 GC ----------
        boolean noJavaTaskRunning = !javaTaskBusy;
        boolean cpuLow = os__cpuLoad < 10.0;
        boolean memoryHigh = os__memUsePct > 75.0;

        if (forceGc || (noJavaTaskRunning && cpuLow && memoryHigh)) {
            // log.info("[MemoryGuard] 条件满足  ->  执行 System.gc()     >>>     forceGc : {}", forceGc);
            log.warn("[MemoryGuard] 条件满足  ->  触发重启脚本 scripts/deploy/restart.sh run     >>>     forceGc : {}", forceGc);


            // System.gc();
            // restartEndpoint.restart();
            restartByScript();
        }
    }


    /**
     * 异步触发项目重启脚本。
     *
     * <p>不能在当前 JVM 内同步执行 restart.sh：脚本会先 stop.sh 杀掉当前 Java 进程，
     * 因此使用 nohup 拉起独立进程，当前 JVM 退出后脚本仍可继续完成 stop -> start。</p>
     */
    private void restartByScript() {
        if (!restartInProgress.compareAndSet(false, true)) {
            log.warn("[MemoryGuard] 已有重启脚本在执行，本次跳过");
            return;
        }


        try {
            Path appHome = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
            Path script = appHome.resolve("scripts/deploy/restart.sh").normalize();
            if (!Files.isRegularFile(script) || !Files.isReadable(script)) {
                log.error("[MemoryGuard] 重启脚本不存在或不可读: {}", script);
                restartInProgress.set(false);
                return;
            }


            Path logDir = appHome.resolve("logs");
            Files.createDirectories(logDir);
            Path logFile = logDir.resolve("restart-trigger.log");


            // 冷却文件跨 JVM 重启保留，避免内存持续高位时每 5 分钟循环重启
            Path cooldownMarker = logDir.resolve(".restart-cooldown");
            if (Files.exists(cooldownMarker)) {
                long age = System.currentTimeMillis() - Files.getLastModifiedTime(cooldownMarker).toMillis();
                if (age < RESTART_COOLDOWN_MS) {
                    log.warn("[MemoryGuard] 距上次重启仅 {} 分钟，处于 {} 分钟冷却期，本次跳过",
                             age / 60000, RESTART_COOLDOWN_MS / 60000);
                    restartInProgress.set(false);
                    return;
                }
            }
            Files.writeString(cooldownMarker, Instant.now().toString(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);


            String bash = Files.isExecutable(Paths.get("/bin/bash")) ? "/bin/bash" : "bash";
            String nohup = Files.isExecutable(Paths.get("/usr/bin/nohup")) ? "/usr/bin/nohup" : "nohup";


            // nohup 使脚本脱离当前 JVM；不 waitFor，避免 stop.sh 杀掉 JVM 后中断重启链路
            ProcessBuilder pb = new ProcessBuilder(nohup, bash, script.toString(), "run");
            pb.directory(appHome.toFile());
            pb.redirectErrorStream(true);
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));


            Process process = pb.start();
            process.onExit().whenComplete((p, err) -> {
                restartInProgress.set(false);
                if (err != null || p.exitValue() != 0) {
                    log.error("[MemoryGuard] 重启脚本执行失败: {}, exit={}",
                              script, p.exitValue(), err);
                }
            });
            log.warn("[MemoryGuard] 已异步触发重启脚本: {} run , pid={} , log={}", script, process.pid(), logFile);


        } catch (Exception e) {
            restartInProgress.set(false);
            log.error("[MemoryGuard] 触发重启脚本失败", e);
        }
    }


    private boolean isJavaTaskBusy() {
        if (taskExecutor.getActiveCount() > 0 || taskExecutor.getQueueSize() > 0) {
            return true;
        }

        return ThreadPoolRegistry.getPoolStats().entrySet().stream()
                                 .filter(e -> e.getKey().endsWith(".ActiveCount")
                                         || e.getKey().endsWith(".QueueSize"))
                                 .anyMatch(e -> Integer.parseInt(e.getValue()) > 0);
    }


    /**
     * 列出当前操作系统上正在运行的 Java 进程详情
     */
    private List<String> listRunningJavaProcesses() {
        OperatingSystem os = systemInfo.getOperatingSystem();
        return os.getProcesses().stream()
                 .filter(p -> p.getCommandLine() != null)
                 .filter(p -> {
                     String cmd = p.getCommandLine().toLowerCase();
                     return cmd.contains("java") || cmd.contains("spring-boot");
                 })
                 .map(p -> String.format("PID=%d, CPU=%.2f%%, Mem=%dMB, Cmd=%s",
                                         p.getProcessID(),
                                         p.getProcessCpuLoadCumulative() * 100, // 或使用 getProcessCpuLoadBetweenTicks
                                         p.getPrivateResidentMemory() / 1024 / 1024,
                                         truncate(p.getCommandLine(), 80)))
                 .toList();


        // OSHI 的 OperatingSystem.getProcesses() 可获取进程快照
        // ProcessHandle.allProcesses() 也是 JDK 9+ 的可选方案
    }


    private String truncate(String s, int max) {
        return s == null ? "" : s.length() <= max ? s : s.substring(0, max) + "...";
    }


//    /**
//     * 判断当前是否有 "Java 任务" 在执行。
//     * 这里给出两种可选策略，实际项目请根据 "任务" 的定义选择。
//     */
//    private boolean isJavaTaskBusy() {
//        // 策略 A（推荐）：检查业务线程池的活跃线程数
//        // 如果项目中有专门处理业务的 ThreadPoolExecutor Bean，注入后判断：
//        //   return threadPoolExecutor.getActiveCount() > 0;
//        // 来源：getActiveCount() 返回正在执行任务的线程数[reference:5][reference:6]
//
//        // 策略 B（兜底）：检查当前 JVM 中非守护、非空闲线程的数量
//        // 排除 JVM 自身后台线程和本监控线程，粗略判断是否存在业务线程
//        long busyThreads = Thread.getAllStackTraces().keySet().stream()
//                                 .filter(t -> t.isAlive() && !t.isDaemon())
//                                 .filter(t -> !t.getName().startsWith("monitor-sched-")) // 排除本任务线程
//                                 .filter(t -> !t.getName().startsWith("DestroyJavaVM"))
//                                 .count();
//
//
//        // 如果只有 main 线程和少量框架线程，视为空闲
//        // 这个阈值需要根据项目实际线程情况调整
//        return busyThreads > 5;
//    }


}