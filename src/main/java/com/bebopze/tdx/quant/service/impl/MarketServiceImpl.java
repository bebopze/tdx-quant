package com.bebopze.tdx.quant.service.impl;

import com.bebopze.tdx.quant.common.config.anno.TotalTime;
import com.bebopze.tdx.quant.common.domain.dto.market.MarketCycleDTO;
import com.bebopze.tdx.quant.common.domain.dto.market.MarketCyclePhaseDTO;
import com.bebopze.tdx.quant.common.util.NumUtil;
import com.bebopze.tdx.quant.dal.entity.QaMarketMidCycleDO;
import com.bebopze.tdx.quant.dal.service.IQaMarketMidCycleService;
import com.bebopze.tdx.quant.parser.tdxdata.MarketReportParser;
import com.bebopze.tdx.quant.service.MarketService;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;


/**
 * 大盘量化
 *
 * @author: bebopze
 * @date: 2025/7/21
 */
@Slf4j
@Service
public class MarketServiceImpl implements MarketService {


    @Autowired
    private IQaMarketMidCycleService qaMarketMidCycleService;


    @TotalTime
    @Override
    public void importMarketMidCycle() {

        List<MarketReportParser.TdxFunResultDTO> dtoList = MarketReportParser.parse();
        Assert.notEmpty(dtoList, "大盘量化 - 导入数据位为空");


        // DTO -> DO
        List<QaMarketMidCycleDO> entityList = dtoList.stream().map(this::convert2DO).collect(Collectors.toList());


        // save -> DB
        qaMarketMidCycleService.deleteAll();
        qaMarketMidCycleService.saveBatch(entityList);
    }


    @Override
    public QaMarketMidCycleDO marketInfo(LocalDate date) {
        QaMarketMidCycleDO entity = qaMarketMidCycleService.getByDate(date);


        // TODO  简单处理：  无数据  ->  取最后一条
        if (null == entity) {
            entity = qaMarketMidCycleService.last();
        }


        return entity;
    }


    @Override
    public MarketCycleDTO currentCycle(LocalDate date) {
        LocalDate queryDate = date == null ? LocalDate.now() : date;


        List<QaMarketMidCycleDO> rows = qaMarketMidCycleService.list()
                                                               .stream()
                                                               .filter(e -> e.getDate() != null && e.getMarketMidStatus() != null)
                                                               .sorted(Comparator.comparing(QaMarketMidCycleDO::getDate))
                                                               .toList();
        if (CollectionUtils.isEmpty(rows)) {
            return null;
        }


        // 顶/底枢轴 = 每个连续 1（底部）/ 3（顶部）状态块的首个交易日。
        List<Pivot> pivots = extractPivots(rows);

        if (CollectionUtils.isEmpty(pivots)) {
            return null;
        }


        QaMarketMidCycleDO selected = null;
        for (QaMarketMidCycleDO row : rows) {
            if (!row.getDate().isAfter(queryDate)) {
                selected = row;
            } else {
                break;
            }
        }
        if (selected == null) {
            return null;
        }


        // 区间：底->顶 / 顶->底；start 包含、end 不包含。
        // 查询日恰好是枢轴时，优先作为新周期的起点（底->顶 或 顶->底）。
        for (int i = 0; i < pivots.size() - 1; i++) {
            Pivot start = pivots.get(i);
            Pivot end = pivots.get(i + 1);
            if (start.status == end.status) {
                continue;
            }
            if (!queryDate.isBefore(start.date) && queryDate.isBefore(end.date)) {
                return buildCycle(queryDate, selected, start, end.date, false);
            }
        }


        // 最后一个枢轴之后：进行中周期，结束日暂取查询日。
        Pivot last = pivots.get(pivots.size() - 1);
        if (!queryDate.isBefore(last.date)) {
            return buildCycle(queryDate, selected, last, queryDate, true);
        }


        return null;
    }

    @Override
    public List<MarketCyclePhaseDTO> marketPhases(LocalDate startDate, LocalDate endDate) {
        LocalDate start = startDate == null ? LocalDate.of(2012, 1, 1) : startDate;
        LocalDate end = endDate == null ? LocalDate.now() : endDate;
        Assert.isTrue(!start.isAfter(end), "startDate 不能大于 endDate");


        List<QaMarketMidCycleDO> rows = qaMarketMidCycleService.list()
                                                               .stream()
                                                               .filter(e -> e.getDate() != null && e.getMarketMidStatus() != null)
                                                               .filter(e -> !e.getDate().isAfter(end))
                                                               .sorted(Comparator.comparing(QaMarketMidCycleDO::getDate))
                                                               .toList();

        List<Pivot> pivots = extractPivots(rows);
        List<MarketCyclePhaseDTO> out = new ArrayList<>();
        for (int i = 0; i < pivots.size() - 1; i++) {
            Pivot a = pivots.get(i);
            Pivot b = pivots.get(i + 1);
            if (a.date.isBefore(start) || b.date.isAfter(end)) continue;
            out.add(phase(a, b, false, b.date));
        }

        if (!pivots.isEmpty()) {
            Pivot last = pivots.getLast();
            if (!last.date.isBefore(start) && last.date.isBefore(end) && !last.date.isAfter(end)) {
                out.add(phase(last, last, true, end));
            }
        }

        return out;
    }

    private static MarketCyclePhaseDTO phase(Pivot start, Pivot end, boolean open, LocalDate endDate) {
        MarketCyclePhaseDTO dto = new MarketCyclePhaseDTO();
        dto.setStartDate(start.date);
        dto.setEndDate(endDate);
        dto.setType(start.status == 1 ? "UP" : "DOWN");
        dto.setStartLabel(start.status == 1 ? "底" : "顶");
        dto.setEndLabel(open ? "当前" : (end.status == 1 ? "底" : "顶"));
        dto.setStartStatus(start.status);
        dto.setEndStatus(open ? null : end.status);
        dto.setOpen(open);
        return dto;
    }

    private static List<Pivot> extractPivots(List<QaMarketMidCycleDO> rows) {
        List<Pivot> pivots = new ArrayList<>();
        Integer lastPivotStatus = null;
        for (QaMarketMidCycleDO row : rows) {
            int status = row.getMarketMidStatus();
            if (status != 1 && status != 3) {
                continue;
            }
            if (lastPivotStatus == null || lastPivotStatus != status) {
                pivots.add(new Pivot(row.getDate(), status));
                lastPivotStatus = status;
            }
        }
        return pivots;
    }

    private MarketCycleDTO buildCycle(LocalDate queryDate,
                                      QaMarketMidCycleDO selected,
                                      Pivot start,
                                      LocalDate endDate,
                                      boolean open) {


        MarketCycleDTO dto = new MarketCycleDTO();

        dto.setDate(queryDate);
        dto.setStatus(selected == null ? null : selected.getMarketMidStatus());
        dto.setType(start.status == 1 ? "UP" : "DOWN");
        dto.setStartDate(start.date);
        dto.setEndDate(endDate);
        dto.setStartLabel(start.status == 1 ? "底" : "顶");
        dto.setEndLabel(open ? "当前" : (start.status == 1 ? "顶" : "底"));
        dto.setOpen(open);
        dto.setLowDay(selected == null ? null : selected.getMarketLowDay());
        dto.setHighDay(selected == null ? null : selected.getMarketHighDay());

        return dto;
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * DTO -> DO
     *
     * @param dto
     * @return
     */
    private QaMarketMidCycleDO convert2DO(MarketReportParser.TdxFunResultDTO dto) {

        QaMarketMidCycleDO entity = new QaMarketMidCycleDO();
        entity.setDate(dto.getDate());


        BigDecimal ma50占比 = dto.getMA50占比();
        entity.setMa50Pct(dto.getMA50占比());


        // -------------------------------------- 大盘

        int 大盘牛熊 = dto.get牛市() == 1 ? 1 : 2;


        // 大盘顶底：1-底部；2- 底->顶；3-顶部；4- 顶->底；
        Integer 大盘顶底_status = dto.get大盘顶底_STATUS();
        Integer 底_DAY = dto.get底_DAY();
        Integer 顶_DAY = dto.get顶_DAY();


        // -------------------------------------- 大盘量化


        // 大盘牛熊
        entity.setMarketBullBearStatus(大盘牛熊);


        // 大盘顶底
        entity.setMarketMidStatus(大盘顶底_status);
        entity.setMarketLowDay(底_DAY);
        entity.setMarketHighDay(顶_DAY);


        // MA50占比
        entity.setMa50Pct(dto.getMA50占比());
        // 仓位
        entity.setPositionPct(calcPositionPct(大盘牛熊, 大盘顶底_status, 底_DAY, 顶_DAY));


        // 月多占比
        entity.setStockMonthBullPct(dto.get个股月多占比());
        entity.setBlockMonthBullPct(dto.get板块月多占比());


        // 新高-新低
        entity.setHighNum(dto.get新高());
        entity.setLowNum(dto.get新低());
        entity.setAllStockNum(dto.get全A());
        entity.setHighLowDiff(dto.get差值());


        // 板块量化
        entity.setBs1Pct(dto.get左侧试仓_占比());
        entity.setBs2Pct(dto.get左侧买_占比());
        entity.setBs3Pct(dto.get右侧买_占比());
        entity.setBs4Pct(dto.get强势卖出_占比());
        entity.setBs5Pct(dto.get左侧卖_占比());
        entity.setBs6Pct(dto.get右侧卖_占比());

        entity.setRightBuyPct(dto.get右侧B_占比());
        entity.setRightSellPct(dto.get右侧S_占比());


        return entity;
    }


    /**
     * 仓位计算
     *
     * @param 大盘牛熊
     * @param 大盘顶底_status
     * @param 底_day
     * @param 顶_day
     * @return
     */
    private BigDecimal calcPositionPct(int 大盘牛熊,
                                       Integer 大盘顶底_status,
                                       Integer 底_day,
                                       Integer 顶_day) {


        // 1-底
        boolean 底 = 大盘顶底_status == 1;
        // 2- 底->顶
        boolean 底_顶 = 大盘顶底_status == 2;
        // 3-顶
        boolean 顶 = 大盘顶底_status == 3;
        // 4- 顶->底
        boolean 顶_底 = 大盘顶底_status == 4;


        // （2- 底->顶；/ 4- 顶->底；）区间   持续天数
        int typeDay = 底_顶 ? 底_day : 顶_day;


        // -------------------------------------- 仓位


        double positionPct = 0.0;

        // 抄底梭哈（底部）   =>   满仓 + 满融
        if (底) {
            positionPct = 100;
        } else if (底_顶) {
            // 底->顶   =>   满仓
            positionPct = 100;
        } else if (顶) {
            // 顶部   =>   轻仓 -> 清仓
            positionPct = 100 - 10 * typeDay / 1;       // 每1天 -> 减仓10%
        } else if (顶_底) {
            // 顶->底   =>   清仓
            positionPct = 5 * typeDay / 20;      // 每20天 -> 加仓5%
        }


        return NumUtil.double2Decimal(positionPct);
    }


    // -----------------------------------------------------------------------------------------------------------------


    @AllArgsConstructor
    private static class Pivot {
        private final LocalDate date;
        private final int status;
    }


    // -----------------------------------------------------------------------------------------------------------------


}