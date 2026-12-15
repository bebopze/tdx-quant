package com.bebopze.tdx.quant.backtest.v3;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2EngineConfig;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2V1Engine;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks.MaskedCombo;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/**
 * 一个 chunk 内按线程拆分组合，每个线程独立扫描日期。
 * 合并后返回完整结果；调用方负责按 comboId 落库。
 */
public final class BtV3ChunkRunner {

    public record ChunkResult(int from, int to, List<BtV2V1Engine.ComboResult> results) {
    }

    public ChunkResult run(Path datasetDir,
                           BtV2Gates gates,
                           BtV2EngineConfig cfg,
                           BtV3ComboSpace.Masks space,
                           int from,
                           int to,
                           int threads,
                           LocalDate startDate,
                           LocalDate endDate,
                           ExecutorService pool) throws Exception {
        int n = Math.max(1, Math.min(threads, to - from));
        List<Future<List<BtV2V1Engine.ComboResult>>> futures = new ArrayList<>(n);
        int size = to - from;
        for (int i = 0; i < n; i++) {
            int a = from + (int) ((long) size * i / n);
            int b = from + (int) ((long) size * (i + 1) / n);
            futures.add(pool.submit(() -> runPart(datasetDir, gates, cfg, space, a, b, startDate, endDate)));
        }
        List<BtV2V1Engine.ComboResult> all = new ArrayList<>((to - from));
        for (Future<List<BtV2V1Engine.ComboResult>> f : futures) {
            all.addAll(f.get());
        }
        return new ChunkResult(from, to, all);
    }

    private List<BtV2V1Engine.ComboResult> runPart(Path datasetDir,
                                                   BtV2Gates gates,
                                                   BtV2EngineConfig cfg,
                                                   BtV3ComboSpace.Masks space,
                                                   int from,
                                                   int to,
                                                   LocalDate startDate,
                                                   LocalDate endDate) throws Exception {
        List<MaskedCombo> combos = new ArrayList<>(to - from);
        for (int id = from; id < to; id++) {
            combos.add(new MaskedCombo(Integer.toString(id), space.data[id], null));
        }
        try (BtV2Dataset ds = BtV2Dataset.open(datasetDir)) {
            BtV2V1Engine engine = new BtV2V1Engine();
            return engine.run(ds, gates, combos, startDate, endDate, cfg).list();
        }
    }
}
