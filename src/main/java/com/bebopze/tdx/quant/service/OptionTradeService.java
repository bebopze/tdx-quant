package com.bebopze.tdx.quant.service;

import com.bebopze.tdx.quant.common.constant.option.OptionTradeTypeEnum;
import com.bebopze.tdx.quant.common.domain.param.OptionTradeBSParam;
import com.bebopze.tdx.quant.common.domain.param.OptionTradeRevokeOrdersParam;
import com.bebopze.tdx.quant.common.domain.param.QuickBuyPositionParam;
import com.bebopze.tdx.quant.common.domain.trade.option.req.OptionGetMaxTradeCountReq;
import com.bebopze.tdx.quant.common.domain.trade.option.resp.*;
import com.bebopze.tdx.quant.common.domain.trade.resp.SHSZQuoteSnapshotResp;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;


/**
 * ETF期权 - BS
 *
 * @author: bebopze
 * @date: 2026/11/11
 */
public interface OptionTradeService {


    /**
     * 我的持仓  ->  账户资金（汇总）+ 持仓列表
     */
    OptionGetAccountFundsResp getAccountFundsAndPositions();


    /**
     * 持仓个股 code列表
     *
     * @param checkLogin 是否检查登录状态：true/false
     * @return
     */
    Set<String> getPosStockCodeSet(boolean checkLogin);


    /**
     * ETF期权 - ETF标的证券 列表
     *
     * @return
     */
    List<SearchTargetDictResp> searchTargetDict();


    /**
     * ETF期权 - 可用合约列表 检索（id字段 -> 支持 [合约编码/合约名称] 模糊搜索）
     *
     * @param targetCode    标的证券code（588000-科创50ETF；159915-创业板ETF；510500-中证500ETF；...）
     * @param callOrPut     合约类型：C-认购；P-认沽；
     * @param id            合约编码（支持 [合约编码/合约名称] 关键词 模糊搜索：10011565/科创50购12月1900）
     * @param contractMonth 合约月份（yyyyMM）
     * @param quoteFlag
     * @return
     */
    List<SearchOptionDictResp> searchOptionDict(String targetCode,
                                                String callOrPut,
                                                String id,
                                                Integer contractMonth,
                                                boolean quoteFlag);


    /**
     * 实时行情
     *
     * @param stockCode
     * @return
     */
    SHSZQuoteSnapshotResp SHSZQuoteSnapshot(String stockCode);


    /**
     * ETF期权 - 最大可交易数量
     *
     * @param req
     * @return
     */
    OptionGetMaxTradeCountResp getMaxTradeCount(OptionGetMaxTradeCountReq req);


    /**
     * 下单 - B/S
     *
     * @param param
     * @return
     */
    Integer bs(OptionTradeBSParam param);


    /**
     * 当日委托单 列表
     *
     * @return
     */
    List<OptionGetOrderResp> getTodayOrders();

    /**
     * 历史委托单 列表
     *
     * @param startDate
     * @param endDate
     * @return
     */
    List<OptionGetOrderResp> getHisOrders(LocalDate startDate, LocalDate endDate);

    /**
     * 全部 可撤单列表
     *
     * @return
     */
    List<OptionGetOrderResp> getRevokeList();


    /**
     * 批量撤单
     *
     * @param paramList
     * @return
     */
    List<OptionRevokeOrderResultDTO> revokeOrders(List<OptionTradeRevokeOrdersParam> paramList);


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 一键清仓     =>     先撤单（如果有[未成交]-[卖单]） ->  再全部卖出
     */
    void quickClearPosition();


    // --------------------------------------------


    /**
     * 一键 等比卖出     =>     指定 合约列表
     *
     * @param sellHybmSet  指定卖出 合约列表
     * @param sellPosPct   指定卖出 持仓比例（%）
     * @param currPricePct （当前价格）涨跌幅比例%
     * @param prevPricePct （昨日收盘价）涨跌幅比例%
     * @param minSellQty   最小卖出数量
     */
    void quickSellPosition(Set<String> sellHybmSet,
                           double sellPosPct,
                           double currPricePct,
                           double prevPricePct,
                           int minSellQty);

    /**
     * 一键清仓     =>     指定 个股列表
     *
     * @param clearStockCodeSet 指定清仓 个股列表
     */
    void quickClearPosition(Set<String> clearStockCodeSet);


    /**
     * 一键买入     =>     指定 个股列表          ->          当前 剩余资金 买入（不清仓 -> old）
     *
     * @param newPositionList 指定买入 个股列表
     */
    void quickBuyPosition(List<QuickBuyPositionParam> newPositionList);


    /**
     * 一键买入（调仓换股）    =>     清仓（old） ->  买入（new）
     *
     * @param newPositionList
     */
    void quickClearAndBuyNewPosition(List<QuickBuyPositionParam> newPositionList);


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 一键 等比买入（调仓换股）    =>     清仓（old） ->  买入（new）
     *
     * @param buyStockCodeSet
     */
    void quickClearAndAvgBuyNewPosition(Set<String> buyStockCodeSet);


    /**
     * 一键 等比买入（调仓换股）    =>     降低手续费（保留exist  ->  买入new）
     *
     * @param buyStockCodeSet
     * @param buyPosPct            买入 持仓比例%（ = 买入总市值 / 净资产）    ->     普通账户：0~100% / 融资账户：0~200%
     * @param singleStockMaxPosPct 单只个股 最大仓位比例%（ = 个股持仓市值 / 净资产）    ->     5~20%
     * @param currPricePct
     * @param prevPricePct
     */
    void keepExistBuyNew(Set<String> buyStockCodeSet,
                         double buyPosPct,
                         double singleStockMaxPosPct,
                         double currPricePct,
                         double prevPricePct);


    /**
     * 成本估算
     *
     * @param buyStockCodeSet
     * @param buyPosPct
     * @param currPricePct
     * @param prevPricePct
     */
    Object buyCost(Set<String> buyStockCodeSet, double buyPosPct, double currPricePct, double prevPricePct);


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 期权总账户   =>   一键 等比减仓（等比卖出）
     *
     * @param newPositionRate 新仓位
     * @param minSellQty      最小卖出数量
     */
    void totalAccount__eqRatioSellPosition(double newPositionRate, int minSellQty);

    /**
     * 当前持仓（以 此刻持仓市值 为100%基准）   =>   一键 等比减仓（等比卖出）
     *
     * @param newPositionRate 新仓位
     * @param minSellQty      最小卖出数量
     */
    void currPos__eqRatioSellPosition(double newPositionRate, int minSellQty);


    /**
     * 一键撤单   =>   撤除所有 [未成交 -> 待报/未报/已报/部成] 委托单
     */
    void quickCancelOrder();


//    /**
//     * 一键再融资（   一键清仓 -> 重置融资     =>     一键融资再买入 -> 一键担保再买入   =>   新剩余 担保资金   ）
//     */
//    void quickResetFinancing();
//
//    /**
//     * 一键取款（   担保比例 >= 300%     ->     隔日 可取款   ）
//     *
//     * @param transferAmount 取款金额（T+1 隔日7点可取）
//     */
//    void quickLowerFinancing(double transferAmount);


    // -----------------------------------------------------------------------------------------------------------------


    void quickOption(String stockCode,
                     String hybm,
                     int basePriceType,
                     double priceRangePct,
                     int rangeTotal,
                     double amount,
                     OptionTradeTypeEnum optionTradeTypeEnum,
                     boolean includeFirstLevel);


}