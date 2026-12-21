package com.bebopze.tdx.quant.service;

import com.bebopze.tdx.quant.common.domain.dto.obt.*;
import com.bebopze.tdx.quant.dal.entity.*;
import com.bebopze.tdx.quant.optionbs.OptionBtParams;

import java.util.List;


/**
 * 期权回测
 *
 * @author: bebopze
 * @date: 2026/12/7
 */
public interface OptionBacktestService {


    OptionBsSubmitDTO submit(OptionBtParams params);

    void cancel(long id);


    OptionBsPageDTO<ObtTaskDO> page(int page,
                                    int size,
                                    String keyword,
                                    Integer status,
                                    String signalMode,
                                    String underlyingCode,
                                    String startDate,
                                    String endDate,
                                    String sortBy,
                                    String sortDir);

    OptionBsTaskDetailDTO detail(long id);

    OptionBsStatsDTO stats(long id, String from, String to);

    List<ObtDailyEquityDO> equity(long id, String from, String to);

    OptionBsPositionPageDTO positions(long id, String date, int page, int size);

    OptionBsPageDTO<ObtTradeDO> trades(long id,
                                       int page,
                                       int size,
                                       String type,
                                       String reason,
                                       String optionCode,
                                       String from,
                                       String to);

    OptionBsPageDTO<ObtCloseRecordDO> closes(long id, int page, int size, String reason, String from, String to);


    List<ObtSignalEventDO> signals(long id);

    List<ObtTaskLogDO> logs(long id, int limit);

    List<OptionBsUnderlyingMetaDTO> underlyings();


    String exportCsv(long id, String type);

}