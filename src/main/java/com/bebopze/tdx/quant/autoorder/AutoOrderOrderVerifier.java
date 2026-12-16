package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.BrokerOrder;
import com.bebopze.tdx.quant.autoorder.AutoOrderDTOs.JobItem;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * 当日委托列表核对。成功提交只看委托是否出现、方向/价格/数量/委托号是否匹配；
 * 是否成交（全部/部分/0）不参与网格成功判定。
 */
public final class AutoOrderOrderVerifier {

    private AutoOrderOrderVerifier() {
    }

    public static BrokerOrder find(List<BrokerOrder> todayOrders, JobItem item, LocalDateTime now) {
        if (todayOrders == null || item == null) return null;
        for (BrokerOrder o : todayOrders) {
            if (o == null) continue;
            if (!matches(o, item, now)) continue;
            return o;
        }
        return null;
    }

    public static boolean matches(BrokerOrder o, JobItem item, LocalDateTime now) {
        if (item.getOrderId() != null && !item.getOrderId().isBlank()) {
            if (item.getOrderId().equals(o.getOrderId()) || item.getOrderId().equals(o.getWtbh())
                    || item.getOrderId().equals(o.getHtxh()) || item.getOrderId().equals(o.getWtph())) {
                return true;
            }
            // 已有明确委托号时，不用模糊字段匹配，防止误认人工单。
            return false;
        }
        String itemCode = item.getContractCode() != null ? item.getContractCode() : item.getCode();
        String oCode = o.getContractCode() != null ? o.getContractCode() : o.getCode();
        if (itemCode == null || oCode == null || !itemCode.equals(oCode)) return false;
        if (!sameSide(item.getSide(), o.getSide())) return false;
        if (item.getQty() != null && o.getQty() != null && !item.getQty().equals(o.getQty())) return false;
        if (item.getPrice() != null && o.getPrice() != null
                && item.getPrice().subtract(o.getPrice()).abs().compareTo(BigDecimal.valueOf(0.0001)) > 0) return false;
        if (item.getSubmittedAt() != null && o.getOrderTime() != null && !sameTimeWindow(o.getOrderTime(), item.getSubmittedAt(), now)) {
            // 没有委托号时这是最后一道误匹配保护；无法解析时按不匹配处理，交由人工。
            return false;
        }
        return true;
    }

    private static boolean sameSide(AutoOrderEnums.Side side, String raw) {
        if (side == null || raw == null) return false;
        String s = raw.toUpperCase(Locale.ROOT);
        boolean buy = s.contains("买") || s.equals("B") || s.equals("BUY") || s.contains("证券买入");
        boolean sell = s.contains("卖") || s.equals("S") || s.equals("SELL") || s.contains("证券卖出");
        return side == AutoOrderEnums.Side.BUY ? buy : sell;
    }

    private static boolean sameTimeWindow(String raw, LocalDateTime submitted, LocalDateTime now) {
        LocalTime t = parseTime(raw);
        if (t == null) return false;
        LocalDateTime candidate = now.toLocalDate().atTime(t);
        return !candidate.isBefore(submitted.minusMinutes(1)) && !candidate.isAfter(now.plusMinutes(1));
    }

    public static LocalTime parseTime(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.trim().replace(":", "");
        try {
            if (s.length() == 6) return LocalTime.parse(s, DateTimeFormatter.ofPattern("HHmmss"));
            if (s.length() == 5) return LocalTime.parse(s, DateTimeFormatter.ofPattern("HHmm"));
            return LocalTime.parse(raw.trim());
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean accepted(String status) {
        if (status == null) return false;
        String s = status.trim();
        if (rejected(s)) return false;
        return s.contains("已报") || s.contains("部成") || s.contains("已成") || s.contains("已撤")
                || s.contains("部撤") || s.contains("成交");
    }

    public static boolean rejected(String status) {
        if (status == null) return false;
        return status.contains("废单") || status.contains("拒绝") || status.contains("废");
    }

    public static boolean terminal(String status) {
        if (status == null) return false;
        return rejected(status) || status.contains("已成") || status.contains("已撤") || status.contains("部撤");
    }

    public static boolean open(String status) {
        return !terminal(status);
    }
}
