package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.*;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.*;
import com.bebopze.tdx.quant.common.constant.TradeTypeEnum;
import com.bebopze.tdx.quant.common.constant.option.OptionPriceTypeEnum;
import com.bebopze.tdx.quant.common.constant.option.OptionTradeTypeEnum;
import com.bebopze.tdx.quant.common.domain.param.OptionTradeBSParam;
import com.bebopze.tdx.quant.common.domain.param.TradeBSParam;
import com.bebopze.tdx.quant.common.domain.trade.option.resp.*;
import com.bebopze.tdx.quant.common.domain.trade.resp.*;
import com.bebopze.tdx.quant.service.OptionTradeService;
import com.bebopze.tdx.quant.service.TradeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 真实券商适配器：复用已有股票/期权 API；不改变手动交易页面。
 */
@Slf4j
@Service
public class LiveAutoOrderBroker implements AutoOrderBroker {

    private final TradeService tradeService;
    private final OptionTradeService optionTradeService;
    private final Map<String, OptionMeta> optionMetaCache = new ConcurrentHashMap<>();

    public LiveAutoOrderBroker(TradeService tradeService, OptionTradeService optionTradeService) {
        this.tradeService = tradeService;
        this.optionTradeService = optionTradeService;
    }

    @Override
    public Account account(AssetType assetType) {
        Account a = new Account();
        a.setAssetType(assetType);
        if (assetType == AssetType.STOCK) {
            QueryCreditNewPosResp r = tradeService.queryCreditNewPosV2();
            if (r != null) {
                a.setMarginAvailable(nvl(r.getMarginavl()));
                a.setGuaranteeAvailable(nvl(r.getAvalmoney()));
                a.setNetAsset(nvl(r.getNetasset()));
            }
        } else {
            OptionGetAccountFundsResp r = optionTradeService.getAccountFundsAndPositions();
            if (r != null) {
                a.setOptionCash(BigDecimal.valueOf(r.getZjkyje()));
                a.setNetAsset(BigDecimal.valueOf(r.getZczz()));
            }
        }
        return a;
    }

    @Override
    public List<Position> positions(AssetType assetType) {
        List<Position> out = new ArrayList<>();
        if (assetType == AssetType.STOCK) {
            QueryCreditNewPosResp r = tradeService.queryCreditNewPosV2();
            if (r == null || r.getStocks() == null) return out;
            for (CcStockInfo x : r.getStocks()) {
                if (x == null || x.getStkcode() == null) continue;
                Position p = new Position();
                p.setAssetType(AssetType.STOCK);
                p.setCode(x.getStkcode());
                p.setName(x.getStkname());
                p.setHoldingQty(x.getStkbal() == null ? 0 : x.getStkbal());
                p.setAvailableQty(x.getStkavl() == null ? 0 : x.getStkavl());
                p.setLastPrice(x.getLastprice());
                out.add(p);
            }
        } else {
            OptionGetAccountFundsResp r = optionTradeService.getAccountFundsAndPositions();
            if (r == null || r.getOptionPositionList() == null) return out;
            for (OptionGetGGQQPositionResp x : r.getOptionPositionList()) {
                if (x == null || x.getHybm() == null) continue;
                Position p = new Position();
                p.setAssetType(AssetType.OPTION);
                p.setCode(x.getHybm());
                p.setContractCode(x.getHydm());
                p.setName(x.getHyjc());
                p.setEtfCode(x.getBdzqdm());
                p.setEtfName(x.getBdzqmc());
                p.setHoldingQty(x.getHysjcc());
                p.setAvailableQty(x.getHykysl());
                p.setPositionSide(x.getCcfx());
                out.add(p);
            }
        }
        return out;
    }

    @Override
    public Quote quote(AssetType assetType, String code) {
        SHSZQuoteSnapshotResp r = assetType == AssetType.OPTION
                ? optionTradeService.SHSZQuoteSnapshot(code)
                : tradeService.SHSZQuoteSnapshot(code);
        if (r == null) throw new IllegalStateException("行情为空: " + code);
        Quote q = new Quote();
        q.setCode(code);
        q.setName(r.getName());
        if (r.getFivequote() != null) {
            q.setPrevClose(BigDecimal.valueOf(r.getFivequote().getYesClosePrice()));
            q.setBid1(BigDecimal.valueOf(r.getFivequote().getBuy1()));
            q.setAsk1(BigDecimal.valueOf(r.getFivequote().getSale1()));
            q.setBid5(BigDecimal.valueOf(r.getFivequote().getBuy5()));
            q.setAsk5(BigDecimal.valueOf(r.getFivequote().getSale5()));
        }
        if (r.getRealtimequote() != null) {
            q.setLast(BigDecimal.valueOf(r.getRealtimequote().getCurrentPrice()));
            q.setTime(r.getRealtimequote().getDateTime());
        }
        if (q.getLast() == null && r.getFivequote() != null) {
            q.setLast(BigDecimal.valueOf(r.getFivequote().getYesClosePrice()));
        }
        if (q.getTime() == null) q.setTime(LocalDateTime.now());
        return q;
    }

    @Override
    public String submit(Plan plan, PlannedOrder order) {
        if (plan.getAssetType() == AssetType.STOCK) {
            TradeBSParam p = new TradeBSParam();
            p.setStockCode(order.getCode());
            p.setStockName(order.getName());
            p.setPrice(order.getPrice());
            p.setAmount(order.getQty());
            int tradeType;
            if (order.getSide() == Side.SELL) {
                tradeType = TradeTypeEnum.SELL.getTradeType();
            } else if (order.getFinanceType() == FinanceType.RZ) {
                tradeType = TradeTypeEnum.RZ_BUY.getTradeType();
            } else {
                tradeType = TradeTypeEnum.ZY_BUY.getTradeType();
            }
            p.setTradeType(tradeType);
            Integer wtbh = tradeService.bs(p);
            if (wtbh == null) throw new IllegalStateException("股票下单未返回委托编号");
            return String.valueOf(wtbh);
        }

        OptionTradeBSParam p = new OptionTradeBSParam();
        p.setEtfCode(order.getEtfCode());
        p.setEtfName(order.getEtfName());
        p.setHybh(order.getContractCode() == null ? order.getCode() : order.getContractCode());
        p.setPrice(order.getPrice());
        p.setAmount(order.getQty());
        p.setOptionPriceTypeEnum(OptionPriceTypeEnum.LMT);
        OptionTradeTypeEnum t = optionTradeType(order);
        p.setOptionTradeTypeEnum(t);
        Integer wtbh = optionTradeService.bs(p);
        if (wtbh == null) throw new IllegalStateException("期权下单未返回委托编号");
        return String.valueOf(wtbh);
    }

    private OptionTradeTypeEnum optionTradeType(PlannedOrder order) {
        if (order.getTradeType() != null && !order.getTradeType().isBlank()) {
            try {
                return OptionTradeTypeEnum.valueOf(order.getTradeType());
            } catch (IllegalArgumentException ignored) {
                // fall through to side mapping
            }
        }
        return order.getSide() == Side.SELL ? OptionTradeTypeEnum.SELL_CLOSE : OptionTradeTypeEnum.BUY_OPEN;
    }

    @Override
    public List<BrokerOrder> todayOrders(AssetType assetType) {
        List<BrokerOrder> out = new ArrayList<>();
        if (assetType == AssetType.STOCK) {
            List<GetOrdersDataResp> list = tradeService.getOrdersData();
            if (list == null) return out;
            for (GetOrdersDataResp x : list) {
                if (x == null) continue;
                BrokerOrder o = new BrokerOrder();
                o.setOrderId(x.getWtbh() == null ? x.getHtxh() : x.getWtbh());
                o.setWtbh(x.getWtbh());
                o.setHtxh(x.getHtxh());
                o.setCode(x.getZqdm());
                o.setName(x.getZqmc());
                String m = x.getMmsm();
                o.setSide(m == null ? null : (m.contains("卖") ? "卖" : "买"));
                o.setPrice(BigDecimal.valueOf(x.getWtjg()));
                o.setQty(x.getWtsl());
                o.setFilledQty(x.getCjsl());
                o.setStatus(x.getWtzt());
                o.setOrderTime(x.getWtsj() == null ? null : x.getWtsj().toString());
                o.setTradeType(x.getXyjylbbz());
                out.add(o);
            }
        } else {
            List<OptionGetOrderResp> list = optionTradeService.getTodayOrders();
            if (list == null) return out;
            for (OptionGetOrderResp x : list) {
                if (x == null) continue;
                BrokerOrder o = new BrokerOrder();
                o.setOrderId(x.getHtxh() == null ? x.getWtph() : x.getHtxh());
                o.setHtxh(x.getHtxh());
                o.setWtph(x.getWtph());
                o.setContractCode(x.getHybm());
                o.setCode(x.getHybm());
                o.setName(x.getHyjc());
                o.setEtfCode(x.getBdzqdm());
                o.setSide(x.getMm());
                o.setPrice(BigDecimal.valueOf(x.getWtjg()));
                o.setQty(x.getWtsl());
                o.setFilledQty(x.getYcjsl());
                o.setStatus(x.getWtzt());
                o.setOrderTime(x.getWtsj());
                o.setTradeType(x.getZqyw());
                out.add(o);
            }
        }
        return out;
    }

    @Override
    public OptionMeta optionMeta(String hybh) {
        if (hybh == null || hybh.isBlank()) return null;
        OptionMeta cached = optionMetaCache.get(hybh);
        if (cached != null) return cached;
        try {
            List<SearchOptionDictResp> list = optionTradeService.searchOptionDict(null, null, hybh, null, false);
            if (list != null) {
                for (SearchOptionDictResp x : list) {
                    if (x != null && hybh.equals(x.getS())) {
                        OptionMeta m = new OptionMeta();
                        m.setHybh(x.getS());
                        m.setName(x.getN());
                        m.setEtfCode(x.getUs());
                        m.setEtfName(x.getUn());
                        optionMetaCache.put(hybh, m);
                        return m;
                    }
                }
            }
        } catch (Exception e) {
            log.warn("查询期权合约 {} 元信息失败: {}", hybh, e.getMessage());
        }
        return null;
    }

    private static LocalDateTime parseQuoteTime(String date, String time) {
        try {
            if (date == null || time == null) return null;
            LocalDate d = LocalDate.parse(date, DateTimeFormatter.ofPattern("yyyyMMdd"));
            LocalTime t = LocalTime.parse(time, DateTimeFormatter.ofPattern("HH:mm:ss"));
            return d.atTime(t);
        } catch (Exception e) {
            return null;
        }
    }

    private static BigDecimal nvl(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
