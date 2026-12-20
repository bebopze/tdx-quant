package com.bebopze.tdx.quant.backtest.v1;

import com.bebopze.tdx.quant.common.constant.TopBlockStrategyEnum;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPageDTO;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.strategy.buy.BuyStrategyFactory;
import com.bebopze.tdx.quant.strategy.sell.SellStrategyFactory;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * V1 个股回测：结果分页查询 + 执行批次（batchNo）历史 / 监控视图。
 *
 * <p>只读取业务列，不读取巨大的 ext_data / trade_stat_result / drawdown_result。</p>
 */
@Service
public class BtV1TaskQueryService {

    /**
     * V1 任务没有 legacyExtData.engineVersion。V2/V3 通过 legacyExtData.engineVersion 标识。
     */
    private static final String V1_CONDITION =
            "JSON_EXTRACT(ext_data, '$.legacyExtData.engineVersion') IS NULL";

    private static final String TASK_COLUMNS = "id,batch_no,stock_type,status,favorite_flag,fail_fast_flag,"
            + "buy_strategy,sell_strategy,top_block_strategy,start_date,end_date,initial_capital,final_capital,"
            + "total_trades,total_trade_amount,initial_nav,final_nav,total_days,total_return_pct,annual_return_pct,"
            + "win_pct,profit_factor,max_drawdown_pct,profit_days_pct,draw_days_pct,loss_days_pct,hold_pos_days_pct,"
            + "clear_pos_days_pct,avg_pos_when_hold_pct,avg_pos_pct,avg_pos_when_hold_count,avg_pos_count,"
            + "sharpe_ratio,gmt_create,gmt_modify";

    private final JdbcTemplate jdbc;
    private final BuyStrategyFactory buyStrategyFactory;
    private final SellStrategyFactory sellStrategyFactory;
    private final RowMapper<BtTaskDO> taskRowMapper = new BeanPropertyRowMapper<>(BtTaskDO.class);

    public BtV1TaskQueryService(JdbcTemplate jdbc,
                                BuyStrategyFactory buyStrategyFactory,
                                SellStrategyFactory sellStrategyFactory) {
        this.jdbc = jdbc;
        this.buyStrategyFactory = buyStrategyFactory;
        this.sellStrategyFactory = sellStrategyFactory;
    }

    // ------------------------------------------------------------------------------------------------
    //                                   结果列表（服务端分页）
    // ------------------------------------------------------------------------------------------------

    public OptionBsPageDTO<BtTaskDO> taskPage(int page, int size, Long taskId, Integer batchNo, String keyword,
                                              Integer status, Integer favoriteFlag, Integer failFastFlag,
                                              LocalDate startDate, LocalDate endDate,
                                              String sortBy, String sortDir) {
        int p = Math.max(1, page);
        int s = Math.max(1, Math.min(size, 200));

        StringBuilder where = new StringBuilder(" WHERE ").append(V1_CONDITION);
        List<Object> args = new ArrayList<>();
        if (taskId != null) {
            where.append(" AND id = ?");
            args.add(taskId);
        }
        if (batchNo != null) {
            where.append(" AND batch_no = ?");
            args.add(batchNo);
        }
        if (status != null) {
            where.append(" AND status = ?");
            args.add(status);
        }
        if (favoriteFlag != null) {
            where.append(" AND favorite_flag = ?");
            args.add(favoriteFlag);
        }
        if (failFastFlag != null) {
            where.append(" AND fail_fast_flag = ?");
            args.add(failFastFlag);
        }
        if (StringUtils.hasText(keyword)) {
            where.append(" AND (CAST(id AS CHAR) LIKE ? OR CAST(batch_no AS CHAR) LIKE ? "
                                 + "OR buy_strategy LIKE ? OR sell_strategy LIKE ? OR top_block_strategy LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        if (startDate != null) {
            where.append(" AND start_date >= ?");
            args.add(startDate);
        }
        if (endDate != null) {
            where.append(" AND end_date <= ?");
            args.add(endDate);
        }

        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM bt_task" + where, Long.class, args.toArray());
        long count = total == null ? 0 : total;

        String orderColumn = sortColumn(sortBy);
        String dir = "asc".equalsIgnoreCase(sortDir) ? "ASC" : "DESC";
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add((p - 1) * s);
        pageArgs.add(s);
        List<BtTaskDO> rows = jdbc.query("SELECT " + TASK_COLUMNS + " FROM bt_task" + where
                                                 + " ORDER BY " + orderColumn + " " + dir + ", id DESC LIMIT ?,?",
                                         taskRowMapper, pageArgs.toArray());

        OptionBsPageDTO<BtTaskDO> dto = new OptionBsPageDTO<>();
        dto.setList(rows == null ? new ArrayList<>() : rows);
        dto.setTotal(count);
        dto.setPage(p);
        dto.setSize(s);
        dto.setPages((count + s - 1) / s);
        return dto;
    }

    private static String sortColumn(String sortBy) {
        String key = StringUtils.hasText(sortBy) ? sortBy.trim() : "totalReturnPct";
        return switch (key) {
            case "id" -> "id";
            case "batchNo" -> "batch_no";
            case "stockType" -> "stock_type";
            case "status" -> "status";
            case "favoriteFlag" -> "favorite_flag";
            case "failFastFlag" -> "fail_fast_flag";
            case "startDate" -> "start_date";
            case "endDate" -> "end_date";
            case "initialCapital" -> "initial_capital";
            case "finalCapital" -> "final_capital";
            case "totalTrades" -> "total_trades";
            case "totalTradeAmount" -> "total_trade_amount";
            case "initialNav" -> "initial_nav";
            case "finalNav" -> "final_nav";
            case "totalDays" -> "total_days";
            case "totalReturn" -> "total_return_pct";
            case "totalReturnPct" -> "total_return_pct";
            case "annualReturn" -> "annual_return_pct";
            case "annualReturnPct" -> "annual_return_pct";
            case "winPct" -> "win_pct";
            case "profitFactor" -> "profit_factor";
            case "maxDrawdownPct" -> "max_drawdown_pct";
            case "sharpeRatio" -> "sharpe_ratio";
            case "gmtCreate" -> "gmt_create";
            case "gmtModify" -> "gmt_modify";
            default -> "total_return_pct";
        };
    }

    // ------------------------------------------------------------------------------------------------
    //                                   执行历史 / 批次监控
    // ------------------------------------------------------------------------------------------------

    public OptionBsPageDTO<BtV1BatchDTO> batchPage(int page, int size, String status, String keyword) {
        int p = Math.max(1, page);
        int s = Math.max(1, Math.min(size, 100));

        List<BtV1BatchDTO> all = batchList().stream()
                                            .filter(x -> !StringUtils.hasText(status) || status.equalsIgnoreCase(x.getStatus()))
                                            .filter(x -> !StringUtils.hasText(keyword) || matchBatch(x, keyword))
                                            .sorted(Comparator.comparing(BtV1BatchDTO::getBatchNo,
                                                                         Comparator.nullsLast(Comparator.reverseOrder())))
                                            .collect(Collectors.toList());

        int from = Math.min(all.size(), (p - 1) * s);
        int to = Math.min(all.size(), from + s);
        OptionBsPageDTO<BtV1BatchDTO> dto = new OptionBsPageDTO<>();
        dto.setList(new ArrayList<>(all.subList(from, to)));
        dto.setTotal(all.size());
        dto.setPage(p);
        dto.setSize(s);
        dto.setPages((all.size() + s - 1) / s);
        return dto;
    }

    public BtV1BatchDTO batchDetail(Integer batchNo) {
        return batchList().stream().filter(x -> batchNo.equals(x.getBatchNo())).findFirst().orElse(null);
    }

    public List<BtV1BatchDTO> batchList() {
        List<BtTaskDO> tasks = jdbc.query("SELECT " + TASK_COLUMNS + " FROM bt_task WHERE "
                                                  + V1_CONDITION + " AND batch_no IS NOT NULL ORDER BY id ASC", taskRowMapper);

        Map<Integer, List<BtTaskDO>> grouped = new TreeMap<>();
        for (BtTaskDO t : tasks) {
            grouped.computeIfAbsent(t.getBatchNo(), k -> new ArrayList<>()).add(t);
        }
        return grouped.entrySet().stream().map(e -> summarize(e.getKey(), e.getValue())).collect(Collectors.toList());
    }

    /**
     * 下一个全库可用的 batchNo（跨 V1/V2/V3 的 bt_task 取 MAX(batch_no)+1）。
     * V1 /exec2 普通新建不会在服务端自动分配批次，前端新建页用它显式传递 batchNo。
     */
    public Integer nextBatchNo() {
        Integer next = jdbc.queryForObject("SELECT COALESCE(MAX(batch_no), 0) + 1 FROM bt_task", Integer.class);
        return next == null ? 1 : next;
    }

    private static boolean matchBatch(BtV1BatchDTO x, String keyword) {
        String k = keyword.trim().toLowerCase();
        return String.valueOf(x.getBatchNo()).contains(k)
                || containsIgnoreCase(x.getTopBlockStrategy(), k)
                || containsIgnoreCase(x.getBuyStrategy(), k)
                || containsIgnoreCase(x.getSellStrategy(), k);
    }

    private static boolean containsIgnoreCase(String s, String k) {
        return s != null && s.toLowerCase().contains(k);
    }

    private static BtV1BatchDTO summarize(Integer batchNo, List<BtTaskDO> tasks) {
        BtV1BatchDTO d = new BtV1BatchDTO();
        d.setBatchNo(batchNo);
        int total = tasks.size();
        int success = 0, running = 0, pending = 0, other = 0, favorite = 0;
        BtTaskDO first = tasks.get(0);
        BtTaskDO best = null;
        LocalDate minStart = null, maxEnd = null;
        LocalDateTime minCreate = null, maxModify = null;
        for (BtTaskDO t : tasks) {
            int st = t.getStatus() == null ? 0 : t.getStatus();
            if (st == 2) success++;
            else if (st == 1) running++;
            else if (st == 3) pending++;
            else other++;
            if (t.getFavoriteFlag() != null && t.getFavoriteFlag() == 1) favorite++;
            if (t.getStartDate() != null && (minStart == null || t.getStartDate().isBefore(minStart)))
                minStart = t.getStartDate();
            if (t.getEndDate() != null && (maxEnd == null || t.getEndDate().isAfter(maxEnd))) maxEnd = t.getEndDate();
            if (t.getGmtCreate() != null && (minCreate == null || t.getGmtCreate().isBefore(minCreate)))
                minCreate = t.getGmtCreate();
            if (t.getGmtModify() != null && (maxModify == null || t.getGmtModify().isAfter(maxModify)))
                maxModify = t.getGmtModify();
            if (t.getFinalNav() != null && (best == null || t.getFinalNav().compareTo(best.getFinalNav()) > 0))
                best = t;
        }
        d.setTaskCount(total);
        d.setSuccessCount(success);
        d.setRunningCount(running);
        d.setPendingUpdateCount(pending);
        d.setOtherCount(other);
        d.setFavoriteCount(favorite);
        d.setProgress(total == 0 ? 0 : (int) Math.round((success + pending) * 100.0 / total));
        if (running > 0) {
            d.setStatus("RUNNING");
            d.setStatusText("进行中");
        } else if (pending > 0) {
            d.setStatus("PENDING_UPDATE");
            d.setStatusText("待更新至最新交易日");
        } else if (success == total) {
            d.setStatus("SUCCESS");
            d.setStatusText("已完成");
        } else {
            d.setStatus("INCOMPLETE");
            d.setStatusText("未完成");
        }
        d.setStockType(first.getStockType());
        d.setTopBlockStrategy(first.getTopBlockStrategy());
        d.setBuyStrategy(first.getBuyStrategy());
        d.setSellStrategy(first.getSellStrategy());
        d.setFailFastFlag(first.getFailFastFlag());
        d.setStartDate(minStart);
        d.setEndDate(maxEnd);
        d.setFirstCreateTime(minCreate);
        d.setLastModifyTime(maxModify);
        if (minCreate != null && maxModify != null) {
            d.setDurationMs(Math.max(0L, Duration.between(minCreate, maxModify).toMillis()));
        }
        if (best != null) {
            d.setBestFinalNav(best.getFinalNav());
            d.setBestTaskId(best.getId());
        }
        return d;
    }

    // ------------------------------------------------------------------------------------------------
    //                                   创建表单选项（运行时枚举）
    // ------------------------------------------------------------------------------------------------

    public Map<String, Object> options() {
        Map<String, Object> out = new LinkedHashMap<>();

        List<Map<String, String>> topBlocks = new ArrayList<>();
        for (TopBlockStrategyEnum e : TopBlockStrategyEnum.values()) {
            if (e == TopBlockStrategyEnum.LV1) { // V1 回测暂无 LV1 主线策略
                continue;
            }
            Map<String, String> m = new LinkedHashMap<>();
            m.put("name", e.name());
            m.put("desc", e.getDesc());
            topBlocks.add(m);
        }
        out.put("topBlockStrategies", topBlocks);
        out.put("buyStrategyKeys", new ArrayList<>(buyStrategyFactory.getStrategyMap().keySet()));
        out.put("sellStrategyKeys", new ArrayList<>(sellStrategyFactory.getStrategyMap().keySet()));

        List<Map<String, Object>> stockTypes = new ArrayList<>();
        stockTypes.add(stockType(1, "A股"));
        stockTypes.add(stockType(2, "ETF"));
        stockTypes.add(stockType(3, "板块"));
        stockTypes.add(stockType(11, "港股"));
        stockTypes.add(stockType(12, "美股"));
        out.put("stockTypes", stockTypes);

        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("topBlockStrategy", "LV3");
        defaults.put("buyStrategyKey", "Random");
        defaults.put("sellStrategyKey", "A");
        defaults.put("buyConList", "SSF多,月多");
        defaults.put("sellConList", "个股S,板块S,主线S");
        defaults.put("chunkYear", 3);
        out.put("defaults", defaults);

        return out;
    }

    private static Map<String, Object> stockType(int value, String label) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("value", value);
        m.put("label", label);
        return m;
    }


}
