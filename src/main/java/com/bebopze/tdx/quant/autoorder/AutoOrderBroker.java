package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.*;

import java.util.List;

/**
 * 自动下单对券商/交易服务的抽象。测试使用 fake，生产使用 LiveAutoOrderBroker。
 */
public interface AutoOrderBroker {

    Account account(AutoOrderEnums.AssetType assetType);

    List<Position> positions(AutoOrderEnums.AssetType assetType);

    Quote quote(AutoOrderEnums.AssetType assetType, String code);

    /**
     * @return 券商返回的委托编号；失败抛出异常
     */
    String submit(Plan plan, PlannedOrder order);

    List<BrokerOrder> todayOrders(AutoOrderEnums.AssetType assetType);

    OptionMeta optionMeta(String hybh);
}
