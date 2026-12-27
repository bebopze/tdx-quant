package com.bebopze.tdx.quant.optionbs;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;


/**
 * sweep 共享的每日合约选择缓存。
 *
 * selectContracts 的结果只由固定配置（underlyings/monthMode/strikes/minBuyDteDays/atmMode）和行情决定，
 * 与候选的 daily/add/step/max 数值无关；因此全部5,313,072候选可共享一次预计算。
 * 返回的 list 每次由 engine 复制，调用方的 replaceSelectedContract 修改不会污染缓存。
 */
public final class OptionBtContractSelectionCache {

    private final Map<LocalDate, List<OptionBtModels.Contract>> calls;
    private final Map<LocalDate, List<OptionBtModels.Contract>> puts;
    private final String key;
    private final ConcurrentHashMap<String, Optional<OptionBtModels.Contract>> rollTargets = new ConcurrentHashMap<>();

    private OptionBtContractSelectionCache(Map<LocalDate, List<OptionBtModels.Contract>> calls,
                                           Map<LocalDate, List<OptionBtModels.Contract>> puts, String key) {
        this.calls = calls;
        this.puts = puts;
        this.key = key;
    }

    public static OptionBtContractSelectionCache build(OptionBtParams params, OptionBtData data) {
        OptionBtEngine template = new OptionBtEngine(params, data, true); // never run; read-only selection
        Map<LocalDate, List<OptionBtModels.Contract>> c = new HashMap<>(data.calendar.size() * 2);
        Map<LocalDate, List<OptionBtModels.Contract>> p = new HashMap<>(data.calendar.size() * 2);
        for (LocalDate date : data.calendar) {
            c.put(date, template.selectContractsForSweep("C", date));
            p.put(date, template.selectContractsForSweep("P", date));
        }
        return new OptionBtContractSelectionCache(c, p, selectionKey(params));
    }

    public boolean compatible(OptionBtParams p) {
        return key.equals(selectionKey(p));
    }

    public List<OptionBtModels.Contract> get(String side, LocalDate date) {
        return "C".equals(side) ? calls.get(date) : puts.get(date);
    }

    /**
     * 按 date|oldCode 懒缓存 roll target；选择逻辑只依赖固定基线（minBuyDte等）。
     */
    public OptionBtModels.Contract rollTarget(String key, Supplier<OptionBtModels.Contract> loader) {
        return rollTargets.computeIfAbsent(key, k -> Optional.ofNullable(loader.get())).orElse(null);
    }

    private static String selectionKey(OptionBtParams p) {
        return String.join(",", p.getUnderlyingCodes()) + "|" + p.getMonthMode() + "|" + String.join(",", p.getStrikes())
                + "|" + p.getAtmMode() + "|" + p.getMinBuyDteDays();
    }

}