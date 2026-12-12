package com.bebopze.tdx.quant.service.impl;

import com.bebopze.tdx.quant.client.EastMoneyTradeAPI;
import com.bebopze.tdx.quant.common.domain.dto.kline.DataInfoDTO;
import com.bebopze.tdx.quant.common.domain.dto.kline.ExtDataDTO;
import com.bebopze.tdx.quant.common.domain.dto.kline.KlineDTO;
import com.bebopze.tdx.quant.common.util.ListUtil;
import com.bebopze.tdx.quant.common.util.PropsUtil;
import com.bebopze.tdx.quant.dal.entity.*;
import com.bebopze.tdx.quant.dal.service.*;
import com.bebopze.tdx.quant.service.DataService;
import com.bebopze.tdx.quant.task.script.EastMoneyLogin;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import static com.bebopze.tdx.quant.common.constant.TdxConst.INDEX_BLOCK;


/**
 * Data
 *
 * @author: bebopze
 * @date: 2025/8/15
 */
@Slf4j
@Service
public class DataServiceImpl implements DataService {


    @Autowired
    private IBaseStockService stockService;

    @Autowired
    private IBaseBlockService blockService;

    @Autowired
    private IBaseOptionUnderlyingService baseOptionUnderlyingService;

    @Autowired
    private IBaseOptionService baseOptionService;


    @Autowired
    private IQaBlockNewRelaStockHisService qaBlockNewRelaStockHisService;

    @Autowired
    private IQaMarketMidCycleService qaMarketMidCycleService;

    @Autowired
    private IConfAccountService confAccountService;


    @Override
    public DataInfoDTO dataInfo() {

        DataInfoDTO info = new DataInfoDTO();


        // stock
        stockDataInfo(info);

        // block
        blockDataInfo(info);

        // optionUnderlying
        optionUnderlyingDataInfo(info);

        // option
        optionDataInfo(info);


        // topBlock
        topBlockDataInfo(info);


        // market
        marketDataInfo(info);


        return info;
    }


    @Override
    public void eastmoneyRefreshSession(String validatekey, String cookie) {
        eastmoneyRefreshSession(validatekey, cookie, true);
    }


    @Override
    public void eastmoneyRefreshSession(String validatekey, String cookie, boolean save2DB) {
        PropsUtil.refreshEastmoneySession(validatekey, cookie);
        EastMoneyTradeAPI.refreshEastmoneySession();


        // [期权模块] 独立登录模块   ->   会话 初始化
        EastMoneyLogin.initOptionSession(validatekey, cookie);


        // 写入DB
        if (save2DB) {
            ConfAccountDO entity = new ConfAccountDO();
            entity.setId(1L);
            entity.setValidatekey(validatekey);
            entity.setCookie(cookie);
            confAccountService.saveOrUpdate(entity);
        }
    }


    private void stockDataInfo(DataInfoDTO info) {

        // 东方财富
        BaseStockDO stockDO = stockService.getByCode("300059");

        KlineDTO klineDTO = ListUtil.last(stockDO.getKlineDTOList());
        ExtDataDTO extDataDTO = ListUtil.last(stockDO.getExtDataDTOList());


        info.setStock_tradeDate(stockDO.getTradeDate());
        info.setStock_updateTime(stockDO.getGmtModify());
        info.setStock_klineDTO(klineDTO);
        info.setStock_extDataDTO(extDataDTO);
    }

    private void blockDataInfo(DataInfoDTO info) {

        // 通达信88
        BaseBlockDO blockDO = blockService.getByCode(INDEX_BLOCK);

        KlineDTO klineDTO = ListUtil.last(blockDO.getKlineDTOList());
        ExtDataDTO extDataDTO = ListUtil.last(blockDO.getExtDataDTOList());


        info.setBlock_tradeDate(blockDO.getTradeDate());
        info.setBlock_updateTime(blockDO.getGmtModify());
        info.setBlock_klineDTO(klineDTO);
        info.setBlock_extDataDTO(extDataDTO);
    }

    private void optionUnderlyingDataInfo(DataInfoDTO info) {

        // 科创50ETF华夏
        BaseOptionUnderlyingDO optionUnderlyingDO = baseOptionUnderlyingService.getByCode("588000");


        KlineDTO klineDTO = ListUtil.last(optionUnderlyingDO.getKlineDTOList());
        ExtDataDTO extDataDTO = ListUtil.last(optionUnderlyingDO.getExtDataDTOList());


        info.setOptionUnderlying_tradeDate(optionUnderlyingDO.getTradeDate());
        info.setOptionUnderlying_updateTime(optionUnderlyingDO.getGmtModify());
        info.setOptionUnderlying_klineDTO(klineDTO);
        info.setOptionUnderlying_extDataDTO(extDataDTO);
    }

    private void optionDataInfo(DataInfoDTO info) {

        // last
        BaseOptionDO optionDO = baseOptionService.last();


        KlineDTO klineDTO = ListUtil.last(optionDO.getKlineDTOList());
        ExtDataDTO extDataDTO = ListUtil.last(optionDO.getExtDataDTOList());


        info.setOption_tradeDate(optionDO.getTradeDate());
        info.setOption_updateTime(optionDO.getGmtModify());
        info.setOption_klineDTO(klineDTO);
        info.setOption_extDataDTO(extDataDTO);
    }

    private void topBlockDataInfo(DataInfoDTO info) {

        QaBlockNewRelaStockHisDO lastEntity = qaBlockNewRelaStockHisService.last();


        if (lastEntity != null) {
            info.setTopBlock_tradeDate(lastEntity.getDate());
            info.setTopBlock_updateTime(lastEntity.getGmtModify());
        }
    }


    private void marketDataInfo(DataInfoDTO info) {

        QaMarketMidCycleDO lastEntity = qaMarketMidCycleService.last();


        info.setMarket_tradeDate(lastEntity.getDate());
        info.setMarket_updateTime(lastEntity.getGmtModify());
    }


}