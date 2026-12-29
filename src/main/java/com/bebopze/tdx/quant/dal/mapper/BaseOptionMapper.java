package com.bebopze.tdx.quant.dal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bebopze.tdx.quant.dal.entity.BaseOptionDO;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;


/**
 * <p>
 * 期权-实时行情 Mapper 接口
 * </p>
 *
 * @author bebopze
 * @since 2026-11-16
 */
public interface BaseOptionMapper extends BaseMapper<BaseOptionDO> {


    /**
     * 某日期 存续合约（简单列，不含 kline_his）
     *
     * @param date           日期（start_date <= date <= end_date）
     * @param underlyingCode 标的code（null = 全部）
     * @return 合约列表
     */
    List<BaseOptionDO> listSimpleInDate(@Param("date") LocalDate date,
                                        @Param("underlyingCode") String underlyingCode);


    /**
     * 某日期 存续合约 的 kline_his（仅 code + blob）
     *
     * @param date           日期
     * @param underlyingCode 标的code（null = 全部）
     * @return 合约列表（仅 code、kline_his、kline_his_raw_len）
     */
    List<BaseOptionDO> listKlineHisInDate(@Param("date") LocalDate date,
                                          @Param("underlyingCode") String underlyingCode);


    /**
     * 回测用：指定标的、存续区间的合约（含 kline_his）
     */
    List<BaseOptionDO> listForBacktest(@Param("codes") List<String> codes,
                                       @Param("startDate") LocalDate startDate,
                                       @Param("endDate") LocalDate endDate);


    /**
     * 标的name（期权表口径，如 50ETF / 300ETF）
     *
     * @param underlyingCode 标的code
     * @return 标的name
     */
    String getUnderlyingName(@Param("underlyingCode") String underlyingCode);


    Long getIdByCode(@Param("code") String code);

    BaseOptionDO getByCode(@Param("code") String code);


    /**
     * 全表最新交易日的期权合约（trade_date 最大，其次 gmt_modify 最大）
     *
     * @return
     */
    BaseOptionDO last();


    List<BaseOptionDO> listAll();

    List<BaseOptionDO> listAllSimple();

    /**
     * >= contractMonth
     *
     * @param contractMonth
     * @return
     */
    List<BaseOptionDO> listByContractMonthFrom(@Param("contractMonth") int contractMonth);

    List<BaseOptionDO> listSimpleByKeyword(@Param("keyword") String keyword);


    /**
     * 指定合约的 kline_his（日更：按 code 批量读取历史K线）
     *
     * @param codes 合约编码（建议每批 ≤ 500）
     * @return 仅 code、kline_his、kline_his_raw_len
     */
    List<BaseOptionDO> listKlineHisByCodes(@Param("codes") List<String> codes);

    /**
     * 指定日期范围内 可能存续的期权合约 的 kline_his（含合约基础字段）
     *
     * @param startDate 开始日期（null = 不限）
     * @param endDate   结束日期（null = 不限）
     * @return 合约列表
     */
    List<BaseOptionDO> listKlineHisForDateRange(@Param("startDate") LocalDate startDate,
                                                @Param("endDate") LocalDate endDate);


    int batchInsert(@Param("list") List<BaseOptionDO> list);

    int batchInsertOrUpdate(@Param("list") List<BaseOptionDO> list);


    int delAllKlineExtData();
}
