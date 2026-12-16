package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.Plan;
import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.PlannedOrder;
import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 股票/ETF 融资-担保拆单纯计算。所有额度以数量传入，便于测试和审计。
 */
public final class AutoOrderBuyPlanner {

    private AutoOrderBuyPlanner() {
    }

    public static List<PlannedOrder> planStockBuy(Plan plan, String code, String name,
                                                  int targetQty, BigDecimal price,
                                                  int maxRzQty, int maxZyQty,
                                                  boolean qtyOptimize) {
        if (targetQty <= 0) throw new AutoOrderBusinessException("目标买入数量必须大于 0");
        int target = floorLot(targetQty);
        if (target <= 0) throw new AutoOrderBusinessException("目标买入数量不足 100 股");
        int rzCap = Math.max(0, floorLot(maxRzQty));
        int zyCap = Math.max(0, floorLot(maxZyQty));

        BuyMode mode = plan.getBuyMode() == null ? BuyMode.ZY_ONLY : plan.getBuyMode();
        int rz;
        int zy;
        switch (mode) {
            case RZ_ZY_PRIORITY -> {
                rz = Math.min(target, rzCap);
                zy = target - rz;
            }
            case ZY_RZ_PRIORITY -> {
                zy = Math.min(target, zyCap);
                rz = target - zy;
            }
            case RZ_ONLY -> {
                rz = target;
                zy = 0;
            }
            case ZY_ONLY -> {
                rz = 0;
                zy = target;
            }
            default -> throw new AutoOrderBusinessException("不支持的买入方式: " + mode);
        }

        if (rz > rzCap || zy > zyCap) {
            if (!qtyOptimize) {
                throw new AutoOrderBusinessException("可买额度不足：目标 " + target + " 股，融资可买 " + rzCap
                        + " 股，担保可买 " + zyCap + " 股");
            }
            // 逐级缩减：先保住第一优先级，再用第二优先级；最终不超过目标。
            switch (mode) {
                case RZ_ZY_PRIORITY -> {
                    rz = Math.min(target, rzCap);
                    zy = Math.min(target - rz, zyCap);
                }
                case ZY_RZ_PRIORITY -> {
                    zy = Math.min(target, zyCap);
                    rz = Math.min(target - zy, rzCap);
                }
                case RZ_ONLY -> rz = Math.min(target, rzCap);
                case ZY_ONLY -> zy = Math.min(target, zyCap);
                default -> { }
            }
        }
        if (rz + zy <= 0) throw new AutoOrderBusinessException("可买数量为 0，预检失败");

        List<PlannedOrder> out = new ArrayList<>();
        // 提交顺序严格按模式的第一优先级，再第二优先级。
        if (mode == BuyMode.ZY_RZ_PRIORITY) {
            if (zy > 0) out.add(order(code, name, price, zy, FinanceType.ZY));
            if (rz > 0) out.add(order(code, name, price, rz, FinanceType.RZ));
        } else {
            if (rz > 0) out.add(order(code, name, price, rz, FinanceType.RZ));
            if (zy > 0) out.add(order(code, name, price, zy, FinanceType.ZY));
        }
        return out;
    }

    private static PlannedOrder order(String code, String name, BigDecimal price, int qty, FinanceType ft) {
        PlannedOrder p = new PlannedOrder();
        p.setRole(ft == FinanceType.RZ ? "BUY_RZ" : "BUY_ZY");
        p.setFinanceType(ft);
        p.setSide(Side.BUY);
        p.setCode(code);
        p.setName(name);
        p.setPrice(price);
        p.setQty(qty);
        p.setTradeType(ft == FinanceType.RZ ? "RZ_BUY" : "ZY_BUY");
        return p;
    }

    public static int floorLot(int qty) {
        return Math.max(0, qty / 100 * 100);
    }

    public static int lots(BigDecimal amount, BigDecimal price) {
        if (amount == null || price == null || price.signum() <= 0) return 0;
        return amount.divide(price.multiply(BigDecimal.valueOf(100)), 0, java.math.RoundingMode.DOWN).intValue() * 100;
    }
}
