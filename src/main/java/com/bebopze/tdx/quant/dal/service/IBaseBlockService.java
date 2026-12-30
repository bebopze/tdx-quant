package com.bebopze.tdx.quant.dal.service;

import com.bebopze.tdx.quant.common.constant.KlineExtDataEnum;
import com.bebopze.tdx.quant.common.constant.UpdateTypeEnum;
import com.bebopze.tdx.quant.dal.entity.BaseBlockDO;
import com.baomidou.mybatisplus.spring.service.IService;

import java.util.Collection;
import java.util.List;
import java.util.Map;


/**
 * <p>
 * 板块/指数-实时行情（以 tdx 为准） 服务类
 * </p>
 *
 * @author bebopze
 * @since 2025-05-09
 */
public interface IBaseBlockService extends IService<BaseBlockDO> {


    Long getIdByCode(String code);

    BaseBlockDO getByCodeAndUpdateType(String code, int updateType);

    BaseBlockDO getByCode(String code);

    BaseBlockDO getSimpleByCode(String code);

    BaseBlockDO getSimpleById(Long id);


    Map<String, Long> codeIdMap();

    Map<String, Long> codeIdMap(Collection<String> blockCodeList);

    Map<Long, String> idCodeMap();


    List<BaseBlockDO> listSimpleByCodeList(Collection<String> blockCodeList);


    /**
     * 细分行业 + 概念板块
     *
     * @param updateTypeEnum
     * @return
     */
    List<BaseBlockDO> listAllRpsKline(UpdateTypeEnum updateTypeEnum);

    List<BaseBlockDO> listAllKline();

    List<BaseBlockDO> listAllKline(boolean refresh);


    List<BaseBlockDO> listAllSimple();

    List<BaseBlockDO> listSimpleByKeyword(String keyword);


    // -----------------------------------------------------------------------------------------------------------------


    boolean updateById(BaseBlockDO entity);

    int batchInsert(List<BaseBlockDO> list);

    int batchInsertOrUpdate(List<BaseBlockDO> list);

    int saveOrUpdateBatch(List<BaseBlockDO> list);


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * HIS 更新前     =>     先 del ALL   ->   kline_ext_data
     *
     * @param klineExtDataEnum
     * @return
     */
    int delAllKlineExtData(KlineExtDataEnum klineExtDataEnum);


}