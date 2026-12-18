package com.bebopze.tdx.quant.backtest.v2.tool;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DatasetBuilder;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2GateLoader;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2EngineConfig;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2SweepEngine;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2V1Engine;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboCodec;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks.MaskedCombo;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2CondV2;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2SupportScan;
import com.bebopze.tdx.quant.backtest.v2.persist.BtV2PersistService;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2Cond;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2Evaluator;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DaySnapshot;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtCompareDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtTaskExtDataDTO;
import com.bebopze.tdx.quant.common.util.CompressUtil;
import com.bebopze.tdx.quant.common.util.PropsUtil;
import com.bebopze.tdx.quant.dal.entity.BaseStockDO;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.*;


/**
 * v2 数据集 / 门禁 / 扫描 / 对账 - 命令行入口（纯 JDBC）。
 *
 * <pre>
 * --cmd=build   构建 day-major 数据集
 * --cmd=gates   构建每日门禁（主线板块 / 大盘）
 * --cmd=sweep   跑 867 组合（有 gates.bin 则走 v1 语义引擎）
 * --cmd=parity  与 DB 中 v1 任务的买入记录做召回对账
 * </pre>
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public class BtV2DatasetCli {


    private static final String DEFAULT_URL = PropsUtil.DATA_SOURCE_URL;

    private static final String INDEX_BLOCK = "880515";


    public static void main(String[] args) throws Exception {
        Map<String, String> p = parse(args);

        String cmd = p.getOrDefault("cmd", "build");
        Path dir = Paths.get(p.getOrDefault("dir", "data/v2"));

        LocalDate start = LocalDate.parse(p.getOrDefault("start", "2017-01-01"));
        LocalDate end = LocalDate.parse(p.getOrDefault("end", LocalDate.now().toString()));
        Set<Integer> types = parseTypes(p.getOrDefault("types", "1,2"));

        String url = p.getOrDefault("url", DEFAULT_URL);
        String user = p.getOrDefault("user", "root");
        String pwd = p.getOrDefault("pwd", "tdx@1234");

        try (Connection cn = DriverManager.getConnection(url, user, pwd)) {

            int[] ymd = loadCalendar(cn, start, end);
            Path datasetDir = dir.resolve(String.format("%s_%s_t%s_v%s", start, end,
                                                        types.stream().sorted().map(String::valueOf)
                                                             .reduce((a, b) -> a + "-" + b).orElse("1-2"),
                                                        com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.VERSION));

            if ("build".equals(cmd)) {
                BtV2DatasetBuilder.BuildReport report = BtV2DatasetBuilder.buildStatic(
                        datasetDir, ymd, types, (afterId, ts, limit) -> page(cn, afterId, ts, limit),
                        Boolean.parseBoolean(p.getOrDefault("force", "false")));
                System.out.println("build report: " + report);
                return;
            }

            try (BtV2Dataset ds = BtV2Dataset.open(datasetDir)) {
                if ("gates".equals(cmd)) {
                    long t0 = System.currentTimeMillis();
                    String[] codes = new String[ds.stockCount()];
                    for (int i = 0; i < codes.length; i++) {
                        codes[i] = ds.universe().code(i);
                    }
                    BtV2Gates gates = BtV2GateLoader.load(cn, ds.calendar().ymdArray(), ds.calendar(), codes);
                    BtV2Gates.write(BtV2Gates.fileOf(datasetDir), gates);
                    System.out.printf("gates: days=%d stocks=%d blocks=%d elapsed=%ds file=%s%n",
                                      gates.dayCount(), gates.stockCount(), gates.blockCount(),
                                      (System.currentTimeMillis() - t0) / 1000, BtV2Gates.fileOf(datasetDir));
                    return;
                }

                if ("sweep".equals(cmd)) {
                    BtV2EngineConfig cfg = buildConfig(p);
                    BtV2Gates gates = BtV2Gates.exists(datasetDir) ? BtV2Gates.read(BtV2Gates.fileOf(datasetDir)) : null;

                    System.out.printf("dataset: stocks=%d days=%d disk=%.1fMB gates=%s%n",
                                      ds.stockCount(), ds.dayCount(), ds.diskBytes() / 1024.0 / 1024.0,
                                      gates != null);

                    int top = Integer.parseInt(p.getOrDefault("top", "20"));
                    if (gates != null) {
                        BtV2V1Engine.SweepResult r = new BtV2V1Engine().run(
                                ds, gates, BtV2ComboMasks.all(3), start, end, cfg);
                        System.out.printf("v1-engine sweep: combos=%d days=%d elapsed=%ds%n",
                                          r.comboCount(), r.dayCount(), r.elapsedMs() / 1000);
                        for (int i = 0; i < Math.min(top, r.list().size()); i++) {
                            print(i, r.list().get(i));
                        }
                    } else {
                        BtV2SweepEngine.SweepResult r = new BtV2SweepEngine().run(
                                ds, BtV2ComboMasks.all(3), start, end, cfg);
                        System.out.printf("simple sweep: combos=%d days=%d elapsed=%ds%n",
                                          r.comboCount(), r.dayCount(), r.elapsedMs() / 1000);
                        for (int i = 0; i < Math.min(top, r.list().size()); i++) {
                            BtV2SweepEngine.ComboResult x = r.list().get(i);
                            System.out.printf("%3d) ret=%8.2f%% nav=%.4f dd=%6.2f%% sharpe=%6.2f win=%5.2f%% trades=%-6d %s%n",
                                              i + 1, x.totalReturnPct(), x.finalNav(), x.maxDrawdownPct(),
                                              x.sharpe(), x.winPct(), x.trades(), x.buyStrategy());
                        }
                    }
                    return;
                }

                if ("mass".equals(cmd)) {
                    BtV2EngineConfig cfg = buildConfig(p);
                    cfg.useCondV2 = true;
                    cfg.etfFallback = false;
                    BtV2Gates gates = BtV2Gates.exists(datasetDir) ? BtV2Gates.read(BtV2Gates.fileOf(datasetDir)) : null;

                    int sample = Integer.parseInt(p.getOrDefault("sample", "30000"));
                    long seed = Long.parseLong(p.getOrDefault("seed", "42"));
                    String out = p.getOrDefault("out", "data/v2/mass-" + sample + ".csv");

                    java.util.Random rnd = new java.util.Random(seed);
                    java.util.List<MaskedCombo> combos = new java.util.ArrayList<>(sample);
                    for (int i = 0; i < sample; i++) {
                        long id = BtV2ComboCodec.randomBuyId(rnd);
                        int[] digits = BtV2ComboCodec.decodeBuy(id);
                        combos.add(new MaskedCombo(BtV2ComboCodec.buyName(id), BtV2ComboCodec.buyMask(digits), null));
                    }

                    System.out.printf("mass run: sample=%d seed=%d gates=%s start=%s end=%s%n",
                                      sample, seed, gates != null, start, end);

                    long t0 = System.currentTimeMillis();
                    BtV2V1Engine.SweepResult r = new BtV2V1Engine().run(ds, gates, combos, start, end, cfg);
                    long elapsed = System.currentTimeMillis() - t0;

                    java.nio.file.Path csv = java.nio.file.Path.of(out);
                    java.nio.file.Files.createDirectories(csv.getParent());
                    try (java.io.BufferedWriter w = java.nio.file.Files.newBufferedWriter(csv)) {
                        w.write("buyStrategy,totalReturnPct,annualReturnPct,maxDrawdownPct,sharpe,winPct,trades,days,avgPosPct,profitFactor,condCount");
                        w.newLine();
                        for (BtV2V1Engine.ComboResult x : r.list()) {
                            w.write(String.format("%s,%.4f,%.4f,%.4f,%.4f,%.4f,%d,%d,%.4f,%.4f,%d",
                                                  csv(x.buyStrategy()), x.totalReturnPct(), x.annualReturnPct(),
                                                  x.maxDrawdownPct(), x.sharpe(), x.winPct(), x.trades(),
                                                  x.days(), x.avgPositionPct(), x.profitFactor(),
                                                  x.buyStrategy().split(",").length));
                            w.newLine();
                        }
                    }

                    int pass = 0;
                    for (BtV2V1Engine.ComboResult x : r.list()) {
                        if (x.trades() >= 50 && x.holdingDays() >= 100 && x.annualReturnPct() > 0
                                && x.maxDrawdownPct() <= 40) {
                            pass++;
                        }
                    }

                    System.out.printf("mass done: combos=%d elapsed=%ds csv=%s (%.1f MB)%n",
                                      r.comboCount(), elapsed / 1000, csv,
                                      java.nio.file.Files.size(csv) / 1024.0 / 1024.0);
                    System.out.printf("filter(trades>=50 & holdDays>=100 & annual>0 & dd<=40): pass=%d (%.2f%%)%n",
                                      pass, pass * 100.0 / r.comboCount());

                    java.util.List<BtV2V1Engine.ComboResult> top = new java.util.ArrayList<>(r.list());
                    top.sort(java.util.Comparator.comparingDouble(BtV2V1Engine.ComboResult::totalReturnPct).reversed());
                    System.out.println("\n== Top 15 by return");
                    for (int i = 0; i < Math.min(15, top.size()); i++) {
                        BtV2V1Engine.ComboResult x = top.get(i);
                        System.out.printf("  %2d) %8.2f%%  dd=%6.2f%%  sharpe=%5.2f  trades=%-6d  %s%n",
                                          i + 1, x.totalReturnPct(), x.maxDrawdownPct(), x.sharpe(), x.trades(),
                                          x.buyStrategy());
                    }

                    top.sort(java.util.Comparator.comparingDouble(
                            (BtV2V1Engine.ComboResult x) -> x.maxDrawdownPct() <= 0 ? 0 : x.annualReturnPct() / x.maxDrawdownPct()
                    ).reversed());
                    System.out.println("\n== Top 10 by annual/dd（calmar）");
                    for (int i = 0; i < Math.min(10, top.size()); i++) {
                        BtV2V1Engine.ComboResult x = top.get(i);
                        System.out.printf("  %2d) calmar=%5.2f  ret=%8.2f%%  dd=%6.2f%%  trades=%-6d  %s%n",
                                          i + 1, x.maxDrawdownPct() <= 0 ? 0 : x.annualReturnPct() / x.maxDrawdownPct(),
                                          x.totalReturnPct(), x.maxDrawdownPct(), x.trades(), x.buyStrategy());
                    }

                    return;
                }

                if ("condcheck".equals(cmd)) {
                    BtV2CondV2.validateAgainstCombiners();
                    System.out.println(BtV2CondV2.describe());
                    System.out.println(BtV2ComboCodec.describe());
                    return;
                }

                if ("support".equals(cmd)) {
                    int samples = Integer.parseInt(p.getOrDefault("samples", "50000"));
                    long seed = Long.parseLong(p.getOrDefault("seed", "42"));
                    BtV2SupportScan.Report r = BtV2SupportScan.run(ds, samples, seed);
                    BtV2SupportScan.print(r);
                    return;
                }

                if ("persist".equals(cmd)) {
                    BtV2Gates g = BtV2Gates.exists(datasetDir) ? BtV2Gates.read(BtV2Gates.fileOf(datasetDir)) : null;
                    if (g == null) {
                        System.out.println("缺少 gates.bin，先执行 --cmd=gates");
                        return;
                    }
                    BtV2EngineConfig cfg = buildConfig(p);
                    int topN = Integer.parseInt(p.getOrDefault("topN", "10"));
                    Integer batchNo = p.containsKey("batchNo") ? Integer.parseInt(p.get("batchNo")) : null;
                    BtV2PersistService.PersistReport rep = new BtV2PersistService().persist(
                            cn, ds, g, BtV2ComboMasks.all(3), start, end, cfg, batchNo, topN,
                            "个股S,板块S,主线S", "LV3", 1);
                    System.out.printf("persist: batchNo=%d combos=%d detail=%d taskIds=%s elapsed=%ds%n",
                                      rep.batchNo(), rep.combos(), rep.detailCombos(),
                                      rep.detailTaskIds(), rep.elapsedMs() / 1000);
                    return;
                }

                if ("explain".equals(cmd)) {
                    explain(ds, datasetDir, LocalDate.parse(p.get("date")), p.get("code"));
                    return;
                }

                if ("parity".equals(cmd)) {
                    parity(cn, ds, datasetDir, Long.parseLong(p.get("taskId")));
                }
            }
        }
    }


    // =================================================================================================================
    // parity

    private static void parity(Connection cn, BtV2Dataset ds, Path datasetDir, long taskId) throws Exception {

        String sql = "SELECT buy_strategy, start_date, end_date, ext_data, total_trades, final_nav"
                + " FROM bt_task WHERE id = ?";
        String buyStrategy;
        LocalDate start;
        LocalDate end;
        BtCompareDTO dto;

        try (PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setLong(1, taskId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    System.out.println("task 不存在：" + taskId);
                    return;
                }
                buyStrategy = rs.getString(1);
                start = rs.getObject(2, LocalDate.class);
                end = rs.getObject(3, LocalDate.class);
                BtTaskExtDataDTO extDataDTO = BtTaskExtDataDTO.parse(rs.getString(4));
                dto = extDataDTO != null && extDataDTO.getBackup() != null
                        ? extDataDTO.getBackup().getBtCompareDTO()
                        : null;
                if (dto == null) {
                    dto = JSON.parseObject(rs.getString(4), BtCompareDTO.class);
                }
                System.out.printf("v1 task: strategy=%s , %s ~ %s , totalTrades=%s , finalNav=%s%n",
                                  buyStrategy, start, end, rs.getInt(5), rs.getBigDecimal(6));
            }
        }

        if (!"D".equals(dto.getBuyStrategyKey())) {
            System.out.println("仅支持 buyStrategyKey=D，当前：" + dto.getBuyStrategyKey());
            return;
        }

        Set<String> keys = new LinkedHashSet<>(Arrays.asList(buyStrategy.split(",")));
        BtV2ComboMasks.MaskedCombo combo = BtV2ComboMasks.of(keys);
        System.out.println("v2 combo mask: " + combo.buyStrategy());

        BtV2Gates gates = BtV2Gates.exists(datasetDir) ? BtV2Gates.read(BtV2Gates.fileOf(datasetDir)) : null;
        if (gates == null) {
            System.out.println("缺少 gates.bin，先执行 --cmd=gates");
            return;
        }

        BtV2V1Engine engine = new BtV2V1Engine();
        Map<Integer, int[]> trace = engine.signalTrace(ds, gates, combo, start, end);
        Map<Integer, int[]> traceAll = engine.signalTrace(ds, gates, combo, start, end, false);
        System.out.printf("v2 signal days=%d (post-gate) , %d (pre-gate)%n", trace.size(), traceAll.size());

        // v1 买入（分片路由）
        int db = (int) (taskId % 2);
        int tbl = (int) ((taskId / 2) % 100);
        String tradeTable = String.format("tdx_bt_%d.bt_trade_record_%d", db, tbl);

        Map<LocalDate, Set<String>> v1Buys = new HashMap<>();
        String sql2 = "SELECT trade_date, stock_code FROM " + tradeTable + " WHERE task_id = ? AND trade_type = 1";
        try (PreparedStatement ps = cn.prepareStatement(sql2)) {
            ps.setLong(1, taskId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    LocalDate d = rs.getObject(1, LocalDate.class);
                    v1Buys.computeIfAbsent(d, k -> new HashSet<>()).add(rs.getString(2));
                }
            }
        }

        int v1TotalAll = v1Buys.values().stream().mapToInt(Set::size).sum();
        int skipped = 0;
        int etfBuys = 0;
        for (Set<String> set : v1Buys.values()) {
            for (String code : set) {
                int ord = ds.universe().indexOf(code);
                if (ord < 0) {
                    skipped++;
                } else if (Objects.equals(ds.universe().type(ord), 2)) {
                    etfBuys++;
                }
            }
        }
        int v1Total = v1TotalAll - skipped - etfBuys;
        int match = 0;
        int matchPrev = 0;
        int v2Total = 0;
        List<String> misses = new ArrayList<>();
        int missedByGate = 0;
        int missedByCond = 0;

        for (Map.Entry<LocalDate, Set<String>> e : v1Buys.entrySet()) {
            LocalDate date = e.getKey();
            int dayIdx = ds.calendar().indexOf(date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth());

            Set<String> v2 = codesOf(ds, trace, dayIdx);
            Set<String> v2Prev = codesOf(ds, trace, dayIdx - 1);
            v2Total += v2.size();

            Set<String> v2All = codesOf(ds, traceAll, dayIdx);
            for (String code : e.getValue()) {
                int ord = ds.universe().indexOf(code);
                if (ord < 0 || Objects.equals(ds.universe().type(ord), 2)) {
                    continue;
                }
                if (v2.contains(code)) {
                    match++;
                } else if (v2Prev.contains(code)) {
                    // v1 的"涨停 -> 次日开盘买"：信号在 D-1，成交在 D
                    matchPrev++;
                } else if (v2All.contains(code)) {
                    missedByGate++;
                    if (misses.size() < 30) {
                        misses.add("G " + date + " " + code);
                    }
                } else {
                    missedByCond++;
                    if (misses.size() < 30) {
                        misses.add("C " + date + " " + code);
                    }
                }
            }
        }

        double recall = v1Total == 0 ? 0 : match * 100.0 / v1Total;
        double recallPrev = v1Total == 0 ? 0 : (match + matchPrev) * 100.0 / v1Total;
        double precision = v2Total == 0 ? 0 : match * 100.0 / v2Total;

        System.out.printf("v1 buys=%d（剔除：无K线=%d , ETF=%d） -> 个股买入=%d , v2 signals=%d , sameDay=%d (recall=%.2f%%) , withPrevDay=%d (recall=%.2f%%) , precision=%.2f%%%n",
                          v1TotalAll, skipped, etfBuys, v1Total, v2Total, match, recall, match + matchPrev, recallPrev, precision);
        System.out.printf("未命中拆分：条件已满足但被门禁过滤=%d , 条件不满足=%d%n", missedByGate, missedByCond);
        System.out.println("未命中的 v1 买入（G=门禁过滤 / C=条件不满足）：" + misses);
    }


    // =================================================================================================================

    private static void explain(BtV2Dataset ds, Path datasetDir, LocalDate date, String code) throws Exception {
        BtV2Gates gates = BtV2Gates.exists(datasetDir) ? BtV2Gates.read(BtV2Gates.fileOf(datasetDir)) : null;
        int d = ds.calendar().indexOf(date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth());
        int s = ds.universe().indexOf(code);
        if (d < 0 || s < 0) {
            System.out.println("date/code 不在数据集：" + date + " " + code);
            return;
        }

        BtV2DaySnapshot today = ds.newSnapshot();
        BtV2DaySnapshot prev = ds.newSnapshot();
        ds.readDay(d, today);
        if (d > 0) {
            ds.readDay(d - 1, prev);
        } else {
            prev = null;
        }
        long[] bits = new long[ds.stockCount()];
        BtV2Evaluator.eval(today, prev, bits);

        System.out.printf("== %s %s (%s) day=%d%n", date, code, ds.universe().name(s), d);
        System.out.printf("close=%s open=%s amo=%s rps50=%s gainN20=%s devC_SSF=%s devH_SSF=%s ma20=%s ma200=%s ssff=%s%n",
                          today.close[s], today.open[s], today.amo[s], today.rps50[s], today.gainN20[s],
                          today.devC_SSF[s], today.devH_SSF[s], today.ma20[s], today.ma200[s], today.ssf[s]);
        System.out.printf("flags(hex)=%016x%n", today.flags[s]);
        for (Map.Entry<String, Integer> e : BtV2Cond.KEY_TO_BIT.entrySet()) {
            System.out.printf("  %-22s %s%n", e.getKey(), ((bits[s] >> e.getValue()) & 1) == 1 ? "✓" : "✗");
        }
        if (gates != null) {
            System.out.println("topBlocks=" + Arrays.toString(gates.topBlockCodes(d)));
            System.out.println("inTopBlock=" + gates.inTopBlock(d, s));
            System.out.println("positionLimitRate=" + gates.positionLimitRate(d) + " bear=" + gates.isBear(d) + " bottom=" + gates.isBottom(d));

            int from = gates.stockBlockStart()[s];
            int to = gates.stockBlockStart()[s + 1];
            StringBuilder sb = new StringBuilder("stockBlocks: ");
            for (int k = from; k < to; k++) {
                int b = gates.stockBlockList()[k];
                short bf = gates.blockFlags(b, d);
                boolean lv3 = (bf & BtV2Gates.B_VALID) != 0
                        && ((bf & BtV2Gates.B_MONTH_BULL) != 0 || (bf & BtV2Gates.B_MA_PRE_EMERGE) != 0)
                        && (bf & BtV2Gates.B_RPS_RED) != 0
                        && (bf & BtV2Gates.B_SSF_BULL) != 0;
                sb.append(gates.blockCode(b)).append("(").append(Integer.toHexString(bf & 0xFFFF))
                  .append(lv3 ? ",LV3" : "").append(") ");
            }
            System.out.println(sb);
        }
    }


    private static Set<String> codesOf(BtV2Dataset ds, Map<Integer, int[]> trace, int dayIdx) {
        if (dayIdx < 0) {
            return Set.of();
        }
        int[] hits = trace.get(dayIdx);
        if (hits == null || hits.length == 0) {
            return Set.of();
        }
        Set<String> set = new HashSet<>(hits.length * 2);
        for (int s : hits) {
            set.add(ds.universe().code(s));
        }
        return set;
    }


    private static String csv(String s) {
        return s == null ? "" : s.replace(',', '/');
    }


    private static void print(int i, BtV2V1Engine.ComboResult r) {
        System.out.printf("%3d) ret=%8.2f%% nav=%.4f dd=%6.2f%% sharpe=%6.2f win=%5.2f%% trades=%-6d sig=%-6d %s%n",
                          i + 1, r.totalReturnPct(), r.finalNav(), r.maxDrawdownPct(),
                          r.sharpe(), r.winPct(), r.trades(), r.signalCount(), r.buyStrategy());
    }


    private static BtV2EngineConfig buildConfig(Map<String, String> p) {
        BtV2EngineConfig cfg = new BtV2EngineConfig();
        cfg.compat = Boolean.parseBoolean(p.getOrDefault("compat", "true"));
        cfg.signalOnly = Boolean.parseBoolean(p.getOrDefault("signalOnly", "false"));
        cfg.maxHoldings = Integer.parseInt(p.getOrDefault("maxHoldings", "10"));
        cfg.marketPositionLimit = Boolean.parseBoolean(p.getOrDefault("marketPosLimit", "true"));
        cfg.singleStockMaxPosPct = Double.parseDouble(p.getOrDefault("singleStockMaxPosPct", "5"));
        cfg.scoreSortN = Integer.parseInt(p.getOrDefault("scoreSortN", "100"));
        cfg.failFast = Boolean.parseBoolean(p.getOrDefault("failFast", "false"));
        if (p.containsKey("failFastMinDiff")) {
            int v = Integer.parseInt(p.get("failFastMinDiff"));
            cfg.failFastMinDiffAStock = v;
            cfg.failFastMinDiffEtf = Math.max(v, 500);
        }
        cfg.stockType = Integer.parseInt(p.getOrDefault("stockType", "1"));
        if (p.containsKey("ztFlag")) {
            cfg.ztFlag = Boolean.parseBoolean(p.get("ztFlag"));
        }
        return cfg;
    }


    private static int[] loadCalendar(Connection cn, LocalDate start, LocalDate end) throws Exception {
        String sql = "SELECT kline_his, kline_his_raw_len FROM base_block WHERE code = ?";
        try (PreparedStatement ps = cn.prepareStatement(sql)) {
            ps.setString(1, INDEX_BLOCK);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("index block not found: " + INDEX_BLOCK);
                }
                byte[] raw = CompressUtil.zstdDecompress(rs.getBytes(1), rs.getInt(2));
                List<String> rows = JSON.parseArray(new String(raw, StandardCharsets.UTF_8), String.class);
                return rows.stream()
                           .map(r -> r.substring(0, 10))
                           .map(LocalDate::parse)
                           .filter(d -> !d.isBefore(start) && !d.isAfter(end))
                           .distinct()
                           .sorted()
                           .mapToInt(d -> d.getYear() * 10000 + d.getMonthValue() * 100 + d.getDayOfMonth())
                           .toArray();
            }
        }
    }


    private static List<BaseStockDO> page(Connection cn, Long afterId, Set<Integer> types, int limit) throws Exception {
        StringBuilder in = new StringBuilder();
        for (int i = 0; i < types.size(); i++) {
            in.append(i == 0 ? "?" : ",?");
        }

        String sql = "SELECT id, code, name, type, kline_his, kline_his_raw_len, ext_data_his, ext_data_his_raw_len"
                + " FROM base_stock"
                + " WHERE type IN (" + in + ")"
                + (afterId == null ? "" : " AND id > ?")
                + " ORDER BY id LIMIT ?";

        try (PreparedStatement ps = cn.prepareStatement(sql)) {
            int idx = 1;
            for (Integer t : types) {
                ps.setInt(idx++, t);
            }
            if (afterId != null) {
                ps.setLong(idx++, afterId);
            }
            ps.setInt(idx, limit);

            List<BaseStockDO> list = new ArrayList<>(limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BaseStockDO e = new BaseStockDO();
                    e.setId(rs.getLong(1));
                    e.setCode(rs.getString(2));
                    e.setName(rs.getString(3));
                    e.setType(rs.getInt(4));
                    e.setKlineHis(rs.getBytes(5));
                    e.setKlineHisRawLen(rs.getInt(6));
                    e.setExtDataHis(rs.getBytes(7));
                    e.setExtDataHisRawLen(rs.getInt(8));
                    list.add(e);
                }
            }
            return list;
        }
    }


    private static Set<Integer> parseTypes(String s) {
        Set<Integer> set = new LinkedHashSet<>();
        for (String t : s.split(",")) {
            if (!t.isBlank()) {
                set.add(Integer.parseInt(t.trim()));
            }
        }
        return set;
    }


    private static Map<String, String> parse(String[] args) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String a : args) {
            if (a.startsWith("--") && a.contains("=")) {
                int i = a.indexOf('=');
                m.put(a.substring(2, i), a.substring(i + 1));
            }
        }
        return m;
    }


}