package com.bebopze.tdx.quant.optionbs;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;


/**
 * 期权BS sweep 标准网格的确定性候选生成器。
 *
 * 固定基线来自已确认的报告；可变结构为 regimeMode × directionMode 的4种组合，
 * 每个生效规则组独立取 daily/add/max 三个数值的全部标准档位（addStep 固定5%）。
 * 每个生效规则组的候选点数为 4×3×1×4 = 48。
 *
 * 候选编号 candidateId 连续且唯一：
 * C  : 0 .. 47                 (48)
 * R  : 48 .. 2,351            (48²)
 * D  : 2,352 .. 4,655         (48²)
 * RD : 4,656 .. 5,313,071     (48⁴)
 */
public final class OptionBtSweepPlanner {

    public static final String PLANNER_VERSION = "optionbs-sweep-grid-v1-user48-20261226";
    public static final String PLAN_FULL = "full";

    public static final double[] DAILY_LEVELS = {0.02, 0.05, 0.10, 0.15};
    public static final double[] ADD_LEVELS = {0.02, 0.05, 0.10};
    public static final double ADD_STEP = 0.05;
    public static final double[] MAX_LEVELS = {0.30, 0.50, 0.80, 1.00};

    public static final int PER_RULE = DAILY_LEVELS.length * ADD_LEVELS.length * MAX_LEVELS.length; // 48
    private static final long POW2 = (long) PER_RULE * PER_RULE;                 // 2304
    private static final long POW4 = POW2 * POW2;                                 // 5,308,416

    public static final long COUNT_C = PER_RULE;
    public static final long COUNT_R = POW2;
    public static final long COUNT_D = POW2;
    public static final long COUNT_RD = POW4;
    public static final long TOTAL_FULL = COUNT_C + COUNT_R + COUNT_D + COUNT_RD; // 5,313,072

    public static final LocalDate DATA_START = LocalDate.of(2019, 12, 23);
    public static final LocalDate DATA_END = LocalDate.of(2026, 12, 25);
    public static final LocalDate WA_START = LocalDate.of(2023, 6, 5);
    public static final LocalDate WA_END = LocalDate.of(2024, 12, 31);
    public static final LocalDate WB_START = LocalDate.of(2025, 1, 1);
    public static final LocalDate WB_END = LocalDate.of(2025, 12, 31);
    public static final LocalDate HOLD_START = LocalDate.of(2026, 1, 1);
    public static final LocalDate HOLD_END = LocalDate.of(2026, 12, 25);

    // active group keys used both for engine mapping and for deterministic summary/hash
    private static final String[] C_GROUPS = {"common"};
    private static final String[] R_GROUPS = {"bull", "bear"};
    private static final String[] D_GROUPS = {"long", "short"};
    private static final String[] RD_GROUPS = {"bullLong", "bullShort", "bearLong", "bearShort"};

    private OptionBtSweepPlanner() {
    }

    public static long totalFull() {
        return TOTAL_FULL;
    }

    /**
     * 已确认锁定基线的工厂（每个候选独立新对象，数据加载/引擎可安全修改其数组）。
     */
    public static OptionBtParams baseParams() {
        OptionBtParams p = new OptionBtParams();
        p.setTaskName("OBT-SWEEP");
        p.setTags(new ArrayList<>(List.of("option-bs-sweep", "v1")));
        p.setRemark("generated sweep candidate");
        p.setStartDate(DATA_START);
        p.setEndDate(DATA_END);
        p.setInitialCapital(10_000_000D);
        p.setCapitalBase("CYCLE_START");
        p.setUnderlyingCodes(new ArrayList<>(List.of("159915", "588000", "510500", "510300", "IM1000")));
        p.setSignalMode("BOTH");
        p.setMonthMode("1,2,3");
        p.setStrikes(new ArrayList<>(List.of("ITM1", "ATM", "OTM1", "OTM2", "OTM3")));
        p.setAtmMode("NEAREST");
        p.setFixedContracts(false);
        p.setExpiryMode("INTRINSIC");
        p.setMinBuyDteDays(30);
        p.setRollDteDays(15);
        p.setRollMode("EQUAL_AMOUNT");
        p.setAllocationMode("CUMULATIVE_EQUAL");
        p.setMarketRegimeMode("COMMON");
        p.setDirectionMode("COMMON");

        // 所有可能生效组统一使用已固定的 addScope=ALL / reenter=false / cash=0。
        // numeric 给一个合法基线；只有当前结构的生效组会在 paramsFor 中被覆盖，inactive 不参与hash。
        initGroup(p, "common", 0.05, 0.10, ADD_STEP, 1.00);
        initGroup(p, "bull", 0.05, 0.10, ADD_STEP, 1.00);
        initGroup(p, "bear", 0.02, 0.15, ADD_STEP, 1.00);
        initGroup(p, "long", 0.05, 0.10, ADD_STEP, 1.00);
        initGroup(p, "short", 0.05, 0.10, ADD_STEP, 1.00);
        initGroup(p, "bullLong", 0.05, 0.10, ADD_STEP, 1.00);
        initGroup(p, "bullShort", 0.01, 0.02, ADD_STEP, 0.30);
        initGroup(p, "bearLong", 0.01, 0.02, ADD_STEP, 0.30);
        initGroup(p, "bearShort", 0.05, 0.10, ADD_STEP, 1.00);

        // sell switches/threshold defaults already match the locked page values.
        p.setCommissionPerContract(2.5D);
        p.setSlippageBps(0D);
        p.setBenchmarkCode("510300");
        p.setRf(0.02D);
        p.setAnnualize365(true);
        p.setEngineVersion("v1.0.0");
        p.setDataVersion("base_option");
        p.setCreator("sweep-bot");
        return p;
    }

    /**
     * 通过 candidateId 唯一地恢复该候选的完整参数（确定性、无共享可变状态）。
     */
    public static OptionBtParams paramsFor(long candidateId) {
        if (candidateId < 0 || candidateId >= TOTAL_FULL) {
            throw new IllegalArgumentException("candidateId out of range: " + candidateId);
        }
        OptionBtParams p = baseParams();
        if (candidateId < COUNT_C) {
            p.setMarketRegimeMode("COMMON");
            p.setDirectionMode("COMMON");
            applyGroup(p, "common", (int) candidateId);
            return p;
        }
        long x = candidateId - COUNT_C;
        if (x < COUNT_R) {
            p.setMarketRegimeMode("SEPARATE");
            p.setDirectionMode("COMMON");
            applyGroup(p, "bull", (int) (x / PER_RULE));
            applyGroup(p, "bear", (int) (x % PER_RULE));
            return p;
        }
        x -= COUNT_R;
        if (x < COUNT_D) {
            p.setMarketRegimeMode("COMMON");
            p.setDirectionMode("SEPARATE");
            applyGroup(p, "long", (int) (x / PER_RULE));
            applyGroup(p, "short", (int) (x % PER_RULE));
            return p;
        }
        x -= COUNT_D;
        int[] g = new int[4];
        for (int i = 3; i >= 0; i--) {
            g[i] = (int) (x % PER_RULE);
            x /= PER_RULE;
        }
        p.setMarketRegimeMode("SEPARATE");
        p.setDirectionMode("SEPARATE");
        for (int i = 0; i < 4; i++) applyGroup(p, RD_GROUPS[i], g[i]);
        return p;
    }

    public static String modeCodeFor(long candidateId) {
        if (candidateId < 0 || candidateId >= TOTAL_FULL)
            throw new IllegalArgumentException("candidateId out of range: " + candidateId);
        if (candidateId < COUNT_C) return "C";
        if (candidateId < COUNT_C + COUNT_R) return "R";
        if (candidateId < COUNT_C + COUNT_R + COUNT_D) return "D";
        return "RD";
    }

    /**
     * 生效组 key 列表（顺序固定，用于文本/哈希/结果）。
     */
    public static String[] activeGroups(String modeCode) {
        return switch (modeCode) {
            case "C" -> C_GROUPS;
            case "R" -> R_GROUPS;
            case "D" -> D_GROUPS;
            case "RD" -> RD_GROUPS;
            default -> throw new IllegalArgumentException("modeCode: " + modeCode);
        };
    }

    /**
     * 生成 hash：包含 plannerVersion、彻底固定的基线，及生效组的数值。
     */
    public static String configHash(OptionBtParams p) {
        StringBuilder b = new StringBuilder(1024);
        b.append(PLANNER_VERSION).append('|')
         .append(p.getStartDate()).append('|').append(p.getEndDate()).append('|')
         .append(String.format(Locale.ROOT, "%.2f", p.getInitialCapital())).append('|')
         .append(p.getCapitalBase()).append('|')
         .append(String.join(",", p.getUnderlyingCodes())).append('|')
         .append(p.getSignalMode()).append('|').append(p.getMonthMode()).append('|')
         .append(String.join(",", p.getStrikes())).append('|')
         .append(p.getAtmMode()).append('|').append(p.isFixedContracts()).append('|')
         .append(p.getExpiryMode()).append('|').append(p.getMinBuyDteDays()).append('|').append(p.getRollDteDays()).append('|')
         .append(p.getRollMode()).append('|').append(p.getAllocationMode()).append('|')
         .append(p.getMarketRegimeMode()).append('|').append(p.getDirectionMode()).append('|')
         .append(p.getCommissionPerContract()).append('|').append(p.getSlippageBps()).append('|')
         .append(p.getBenchmarkCode()).append('|').append(p.getRf()).append('|').append(p.isAnnualize365()).append('|');
        String mode = modeCode(p);
        for (String key : activeGroups(mode)) {
            RuleValues v = values(p, key);
            b.append(key).append(':').append(f(v.daily)).append(',').append(f(v.add)).append(',')
             .append(f(v.step)).append(',').append(f(v.max)).append(',').append(f(v.cash)).append(',')
             .append(v.scope).append(',').append(v.reenter).append(';');
        }
        // sell flags and thresholds are immutable baseline but include them in the config identity.
        b.append(p.isEnableRight()).append(p.isEnableLeft2()).append(p.isEnableLeft1()).append(p.isEnableStrong())
         .append(p.isEnableSignalSell()).append(p.isEnableAccountTp()).append(p.isEnableSingleTp())
         .append('|').append(f(p.getSingleTpStepPct())).append(',').append(f(p.getSingleTpReducePct())).append(',')
         .append(f(p.getAccountTpStepPct())).append(',').append(f(p.getAccountTpReducePct())).append(',')
         .append(f(p.getSignalSellDailyPct())).append(',').append(f(p.getStrongSellPct())).append(',')
         .append(f(p.getLeft1SellPct())).append(',').append(f(p.getLeft2SellPct()));
        return sha256Hex(b.toString());
    }

    private static String modeCode(OptionBtParams p) {
        boolean r = "SEPARATE".equalsIgnoreCase(p.getMarketRegimeMode());
        boolean d = "SEPARATE".equalsIgnoreCase(p.getDirectionMode());
        return r && d ? "RD" : r ? "R" : d ? "D" : "C";
    }

    private record RuleValues(double daily, double add, double step, double max, double cash, String scope,
                              boolean reenter) {
    }

    private static RuleValues values(OptionBtParams p, String key) {
        return switch (key) {
            case "common" ->
                    new RuleValues(p.getDailyBuyPct(), p.getAddBuyPct(), p.getAddStepPct(), p.getMaxPositionPct(), p.getCashReservePct(), p.getAddScope(), p.isReenterOnNewCycle());
            case "bull" ->
                    new RuleValues(p.getBullDailyBuyPct(), p.getBullAddBuyPct(), p.getBullAddStepPct(), p.getBullMaxPositionPct(), p.getBullCashReservePct(), p.getBullAddScope(), p.isBullReenterOnNewCycle());
            case "bear" ->
                    new RuleValues(p.getBearDailyBuyPct(), p.getBearAddBuyPct(), p.getBearAddStepPct(), p.getBearMaxPositionPct(), p.getBearCashReservePct(), p.getBearAddScope(), p.isBearReenterOnNewCycle());
            case "long" ->
                    new RuleValues(p.getLongDailyBuyPct(), p.getLongAddBuyPct(), p.getLongAddStepPct(), p.getLongMaxPositionPct(), p.getLongCashReservePct(), p.getLongAddScope(), p.isLongReenterOnNewCycle());
            case "short" ->
                    new RuleValues(p.getShortDailyBuyPct(), p.getShortAddBuyPct(), p.getShortAddStepPct(), p.getShortMaxPositionPct(), p.getShortCashReservePct(), p.getShortAddScope(), p.isShortReenterOnNewCycle());
            case "bullLong" ->
                    new RuleValues(p.getBullLongDailyBuyPct(), p.getBullLongAddBuyPct(), p.getBullLongAddStepPct(), p.getBullLongMaxPositionPct(), p.getBullLongCashReservePct(), p.getBullLongAddScope(), p.isBullLongReenterOnNewCycle());
            case "bullShort" ->
                    new RuleValues(p.getBullShortDailyBuyPct(), p.getBullShortAddBuyPct(), p.getBullShortAddStepPct(), p.getBullShortMaxPositionPct(), p.getBullShortCashReservePct(), p.getBullShortAddScope(), p.isBullShortReenterOnNewCycle());
            case "bearLong" ->
                    new RuleValues(p.getBearLongDailyBuyPct(), p.getBearLongAddBuyPct(), p.getBearLongAddStepPct(), p.getBearLongMaxPositionPct(), p.getBearLongCashReservePct(), p.getBearLongAddScope(), p.isBearLongReenterOnNewCycle());
            case "bearShort" ->
                    new RuleValues(p.getBearShortDailyBuyPct(), p.getBearShortAddBuyPct(), p.getBearShortAddStepPct(), p.getBearShortMaxPositionPct(), p.getBearShortCashReservePct(), p.getBearShortAddScope(), p.isBearShortReenterOnNewCycle());
            default -> throw new IllegalArgumentException("group key: " + key);
        };
    }

    private static void initGroup(OptionBtParams p, String key, double daily, double add, double step, double max) {
        switch (key) {
            case "common" -> {
                p.setDailyBuyPct(daily);
                p.setAddBuyPct(add);
                p.setAddStepPct(step);
                p.setMaxPositionPct(max);
                p.setCashReservePct(0);
                p.setAddScope("ALL");
                p.setReenterOnNewCycle(false);
            }
            case "bull" -> {
                p.setBullDailyBuyPct(daily);
                p.setBullAddBuyPct(add);
                p.setBullAddStepPct(step);
                p.setBullMaxPositionPct(max);
                p.setBullCashReservePct(0);
                p.setBullAddScope("ALL");
                p.setBullReenterOnNewCycle(false);
            }
            case "bear" -> {
                p.setBearDailyBuyPct(daily);
                p.setBearAddBuyPct(add);
                p.setBearAddStepPct(step);
                p.setBearMaxPositionPct(max);
                p.setBearCashReservePct(0);
                p.setBearAddScope("ALL");
                p.setBearReenterOnNewCycle(false);
            }
            case "long" -> {
                p.setLongDailyBuyPct(daily);
                p.setLongAddBuyPct(add);
                p.setLongAddStepPct(step);
                p.setLongMaxPositionPct(max);
                p.setLongCashReservePct(0);
                p.setLongAddScope("ALL");
                p.setLongReenterOnNewCycle(false);
            }
            case "short" -> {
                p.setShortDailyBuyPct(daily);
                p.setShortAddBuyPct(add);
                p.setShortAddStepPct(step);
                p.setShortMaxPositionPct(max);
                p.setShortCashReservePct(0);
                p.setShortAddScope("ALL");
                p.setShortReenterOnNewCycle(false);
            }
            case "bullLong" -> {
                p.setBullLongDailyBuyPct(daily);
                p.setBullLongAddBuyPct(add);
                p.setBullLongAddStepPct(step);
                p.setBullLongMaxPositionPct(max);
                p.setBullLongCashReservePct(0);
                p.setBullLongAddScope("ALL");
                p.setBullLongReenterOnNewCycle(false);
            }
            case "bullShort" -> {
                p.setBullShortDailyBuyPct(daily);
                p.setBullShortAddBuyPct(add);
                p.setBullShortAddStepPct(step);
                p.setBullShortMaxPositionPct(max);
                p.setBullShortCashReservePct(0);
                p.setBullShortAddScope("ALL");
                p.setBullShortReenterOnNewCycle(false);
            }
            case "bearLong" -> {
                p.setBearLongDailyBuyPct(daily);
                p.setBearLongAddBuyPct(add);
                p.setBearLongAddStepPct(step);
                p.setBearLongMaxPositionPct(max);
                p.setBearLongCashReservePct(0);
                p.setBearLongAddScope("ALL");
                p.setBearLongReenterOnNewCycle(false);
            }
            case "bearShort" -> {
                p.setBearShortDailyBuyPct(daily);
                p.setBearShortAddBuyPct(add);
                p.setBearShortAddStepPct(step);
                p.setBearShortMaxPositionPct(max);
                p.setBearShortCashReservePct(0);
                p.setBearShortAddScope("ALL");
                p.setBearShortReenterOnNewCycle(false);
            }
            default -> throw new IllegalArgumentException("group key: " + key);
        }
    }

    /**
     * 将某个规则点索引(0..47)解码并应用到参数：daily 4 × add 3 × max 4，最内层 max。
     */
    private static void applyGroup(OptionBtParams p, String key, int index) {
        int dailyI = index / (ADD_LEVELS.length * MAX_LEVELS.length);
        int rem = index % (ADD_LEVELS.length * MAX_LEVELS.length);
        int addI = rem / MAX_LEVELS.length;
        int maxI = rem % MAX_LEVELS.length;
        double daily = DAILY_LEVELS[dailyI];
        double add = ADD_LEVELS[addI];
        double max = MAX_LEVELS[maxI];
        switch (key) {
            case "common" -> {
                p.setDailyBuyPct(daily);
                p.setAddBuyPct(add);
                p.setAddStepPct(ADD_STEP);
                p.setMaxPositionPct(max);
            }
            case "bull" -> {
                p.setBullDailyBuyPct(daily);
                p.setBullAddBuyPct(add);
                p.setBullAddStepPct(ADD_STEP);
                p.setBullMaxPositionPct(max);
            }
            case "bear" -> {
                p.setBearDailyBuyPct(daily);
                p.setBearAddBuyPct(add);
                p.setBearAddStepPct(ADD_STEP);
                p.setBearMaxPositionPct(max);
            }
            case "long" -> {
                p.setLongDailyBuyPct(daily);
                p.setLongAddBuyPct(add);
                p.setLongAddStepPct(ADD_STEP);
                p.setLongMaxPositionPct(max);
            }
            case "short" -> {
                p.setShortDailyBuyPct(daily);
                p.setShortAddBuyPct(add);
                p.setShortAddStepPct(ADD_STEP);
                p.setShortMaxPositionPct(max);
            }
            case "bullLong" -> {
                p.setBullLongDailyBuyPct(daily);
                p.setBullLongAddBuyPct(add);
                p.setBullLongAddStepPct(ADD_STEP);
                p.setBullLongMaxPositionPct(max);
            }
            case "bullShort" -> {
                p.setBullShortDailyBuyPct(daily);
                p.setBullShortAddBuyPct(add);
                p.setBullShortAddStepPct(ADD_STEP);
                p.setBullShortMaxPositionPct(max);
            }
            case "bearLong" -> {
                p.setBearLongDailyBuyPct(daily);
                p.setBearLongAddBuyPct(add);
                p.setBearLongAddStepPct(ADD_STEP);
                p.setBearLongMaxPositionPct(max);
            }
            case "bearShort" -> {
                p.setBearShortDailyBuyPct(daily);
                p.setBearShortAddBuyPct(add);
                p.setBearShortAddStepPct(ADD_STEP);
                p.setBearShortMaxPositionPct(max);
            }
            default -> throw new IllegalArgumentException("group key: " + key);
        }
    }

    private static String f(double v) {
        return String.format(Locale.ROOT, "%.4f", v);
    }

    private static String sha256Hex(String s) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }


}