package com.bebopze.tdx.quant.service;

import com.bebopze.tdx.quant.common.domain.dto.option.MonthOptionDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionBothDownDateDTO;
import com.bebopze.tdx.quant.common.domain.dto.base.OptionDTO;
import com.bebopze.tdx.quant.common.domain.dto.base.OptionEtfInfoDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionKlineDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionUnderlyingDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionUnderlyingKlineDTO;

import java.time.LocalDate;
import java.util.List;
import java.math.BigDecimal;

/**
 * 期权
 *
 * @author: bebopze
 * @date: 2026/11/16
 */
public interface OptionService {


    /**
     * 某日期 存续合约 分组列表（合约月份 - 认购列表/认沽列表）
     *
     * @param date 日期
     * @return 月份分组列表（全部标的）
     */
    List<MonthOptionDTO> listOptionInDate(LocalDate date);


    /**
     * 某日期 存续合约 分组列表（T型报价）
     *
     * @param underlyingCode 标的code（null/空 = 全部标的）
     * @param date           日期
     * @return 月份分组列表（按 标的 + 合约月份 升序）
     */
    List<MonthOptionDTO> listOptionInDate(String underlyingCode, LocalDate date);

    /**
     * 认购/认沽双跌、双涨日期列表（按交易日聚合）
     *
     * @param startDate          开始日期（null = 不限）
     * @param endDate            结束日期（null = 不限）
     * @param upThresholdPct     标的上涨日双跌占比阈值（%）；null = 默认 60
     * @param downThresholdPct   标的下跌日双涨占比阈值（%）；null = 默认 60
     * @param underlyingDirection 标的涨跌方向：null/空 = 上涨+下跌；UP/上涨；DOWN/下跌
     * @param nearMonths         合约月份近N期：null = 默认 1（当期）
     * @return 命中的日期列表（日期倒序）
     */
    List<OptionBothDownDateDTO> listBothDownDates(LocalDate startDate, LocalDate endDate,
                                                  BigDecimal upThresholdPct, BigDecimal downThresholdPct,
                                                  String underlyingDirection, Integer nearMonths);


    /**
     * 某日期 存续合约 的 标的列表（含标的ETF行情）
     *
     * @param date 日期
     * @return 标的列表
     */
    List<OptionUnderlyingDTO> listUnderlyingInDate(LocalDate date);


    /**
     * 单合约 K线（合约详情 / 合约K线弹窗）
     *
     * @param optionCode 合约编码
     * @return 合约K线
     */
    OptionKlineDTO optionKline(String optionCode);


    /**
     * 标的ETF K线（所选日期 前后 months 个月）
     *
     * @param underlyingCode 标的code
     * @param date           所选日期（null = 今天）
     * @param months         前后月份数（null/<=0 = 3）
     * @return 标的K线
     */
    OptionUnderlyingKlineDTO underlyingKline(String underlyingCode, LocalDate date, Integer months);


    /**
     * 交易日列表（取自 标的ETF 日K，用于 T型报价 日期翻页/校验）
     *
     * @param underlyingCode 标的code（null = 默认 510300）
     * @param from           起始日期（null = 不限）
     * @param to             结束日期（null = 不限）
     * @return 交易日列表（升序）
     */
    List<LocalDate> tradeDates(String underlyingCode, LocalDate from, LocalDate to);


    // -----------------------------------------------------------------------------------------------------------------


    OptionDTO info(String optionCode);

    OptionEtfInfoDTO optionEtfInfo(String optionCode);
}
