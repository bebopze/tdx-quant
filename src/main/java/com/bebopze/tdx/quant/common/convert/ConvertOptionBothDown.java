package com.bebopze.tdx.quant.common.convert;

import com.bebopze.tdx.quant.common.domain.dto.kline.KlineDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionBothDownDateDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionBothDownLegDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionBothDownPairDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionBothDownUnderlyingDTO;
import com.bebopze.tdx.quant.dal.entity.BaseOptionDO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.MapUtils;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;


/**
 * 期权 认购/认沽 双跌、双涨 统计器
 *
 * <p>
 * 配对口径：同一标的 + 同一到期月份 + 同一行权价 + 同一合约乘数（除权调整合约与标准合约并存时区分系列），
 * 一只认购 + 一只认沽。
 * <br>
 * 涨跌口径：当日收盘价与上一根日K收盘价比较（不使用通达信历史K线中的涨跌幅字段，统一重算）。
 * 上市首日只有一根日K、没有前收盘价的合约仍计入有效配对分母，但不能判定为涨/跌。
 * <br>
 * 命中口径：
 * <ul>
 * <li>标的上涨：认购、认沽同时下跌的配对数占比 > 阈值</li>
 * <li>标的下跌：认购、认沽同时上涨的配对数占比 > 阈值</li>
 * <li>标的平盘：不命中</li>
 * </ul>
 * 占比 = 对应配对数量 ÷ 当日该标的全部有效配对数 × 100%；仅统计当日两腿都有日K的配对。
 *
 * @author: bebopze
 * @date: 2026/12/29
 */
@Slf4j
@Deprecated
public class ConvertOptionBothDown {


    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal DEFAULT_THRESHOLD_PCT = new BigDecimal("60");
    private static final int DEFAULT_NEAR_MONTHS = 1;
    private static final int MAX_NEAR_MONTHS = 4;

    public static final String DIRECTION_UP = "UP";
    public static final String DIRECTION_DOWN = "DOWN";
    public static final String MATCH_BOTH_DOWN = "BOTH_DOWN";
    public static final String MATCH_BOTH_UP = "BOTH_UP";


    /**
     * 校验查询参数
     *
     * @param startDate           开始日期（null = 不限）
     * @param endDate             结束日期（null = 不限）
     * @param upThresholdPct      标的上涨日双跌占比阈值（%）；null = 默认 60
     * @param downThresholdPct    标的下跌日双涨占比阈值（%）；null = 默认 60
     * @param underlyingDirection 标的涨跌方向：null/空 = 上涨+下跌；UP/上涨；DOWN/下跌
     * @param nearMonths          合约月份近N期：null = 默认 1（当期）
     */
    public static void validate(LocalDate startDate, LocalDate endDate,
                                BigDecimal upThresholdPct, BigDecimal downThresholdPct,
                                String underlyingDirection, Integer nearMonths) {

        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            throw new IllegalArgumentException("开始日期不能晚于结束日期");
        }

        validateThreshold(upThresholdPct);
        validateThreshold(downThresholdPct);
        normalizeDirection(underlyingDirection);

        if (nearMonths != null && (nearMonths < 1 || nearMonths > MAX_NEAR_MONTHS)) {
            throw new IllegalArgumentException("合约月份近N期非法：需在 1-4 期之间");
        }
    }

    private static void validateThreshold(BigDecimal thresholdPct) {
        if (thresholdPct != null
                && (thresholdPct.compareTo(BigDecimal.ZERO) < 0 || thresholdPct.compareTo(HUNDRED) > 0)) {
            throw new IllegalArgumentException("双跌/双涨占比阈值非法：需在 0%-100% 之间");
        }
    }


    /**
     * 标的涨跌方向参数归一化
     *
     * @param direction null/空 = 上涨+下跌；UP/上涨 = 仅上涨；DOWN/下跌 = 仅下跌
     * @return null（全部） / UP / DOWN
     */
    public static String normalizeDirection(String direction) {
        if (!StringUtils.hasText(direction)) {
            return null;
        }
        String value = direction.trim();
        if ("UP".equalsIgnoreCase(value) || "上涨".equals(value) || "标的上涨".equals(value)) {
            return DIRECTION_UP;
        }
        if ("DOWN".equalsIgnoreCase(value) || "下跌".equals(value) || "标的下跌".equals(value)) {
            return DIRECTION_DOWN;
        }
        throw new IllegalArgumentException("标的涨跌方向非法：仅支持 UP（上涨）/ DOWN（下跌），空 = 上涨+下跌");
    }


    /**
     * 组装 按日期聚合的 命中结果
     *
     * @param contractList        期权合约（含 kline_his）
     * @param underlyingBarMap    标的日K：underlyingCode -> K线列表
     * @param startDate           开始日期（null = 不限）
     * @param endDate             结束日期（null = 不限）
     * @param upThresholdPct      标的上涨日双跌占比阈值（%）；严格大于该值才命中；null = 默认 60
     * @param downThresholdPct    标的下跌日双涨占比阈值（%）；严格大于该值才命中；null = 默认 60
     * @param underlyingDirection 标的涨跌方向：null/空 = 上涨+下跌；UP/上涨；DOWN/下跌
     * @param nearMonths          合约月份近N期：null = 默认 1（当期）
     * @return 命中的日期列表（日期倒序）
     */
    public static List<OptionBothDownDateDTO> build(List<BaseOptionDO> contractList,
                                                    Map<String, List<KlineDTO>> underlyingBarMap,
                                                    LocalDate startDate,
                                                    LocalDate endDate,
                                                    BigDecimal upThresholdPct,
                                                    BigDecimal downThresholdPct,
                                                    String underlyingDirection,
                                                    Integer nearMonths) {

        validate(startDate, endDate, upThresholdPct, downThresholdPct, underlyingDirection, nearMonths);


        String directionFilter = normalizeDirection(underlyingDirection);
        BigDecimal upThreshold = upThresholdPct == null ? DEFAULT_THRESHOLD_PCT : upThresholdPct;
        BigDecimal downThreshold = downThresholdPct == null ? DEFAULT_THRESHOLD_PCT : downThresholdPct;
        int nearMonthLimit = nearMonths == null ? DEFAULT_NEAR_MONTHS : nearMonths;
        if (contractList == null || contractList.isEmpty() || underlyingBarMap == null || underlyingBarMap.isEmpty()) {
            return new ArrayList<>();
        }

        // 1、每个标的的「日期 -> 标的涨跌方向」
        Map<String, Map<LocalDate, UnderlyingDay>> underlyingDaysByCode = new HashMap<>();
        for (Map.Entry<String, List<KlineDTO>> entry : underlyingBarMap.entrySet()) {
            Map<LocalDate, UnderlyingDay> days = underlyingDays(entry.getValue(), startDate, endDate, directionFilter);
            if (!days.isEmpty()) {
                underlyingDaysByCode.put(entry.getKey(), days);
            }
        }
        if (MapUtils.isEmpty(underlyingDaysByCode)) {
            return new ArrayList<>();
        }

        // 2、按标的拆分；只统计有标的日K方向的标的
        Map<String, List<BaseOptionDO>> byUnderlying = new LinkedHashMap<>();
        for (BaseOptionDO contract : contractList) {
            if (!usable(contract) || !underlyingDaysByCode.containsKey(contract.getUnderlyingCode())) {
                continue;
            }
            byUnderlying.computeIfAbsent(contract.getUnderlyingCode(), k -> new ArrayList<>()).add(contract);
        }

        // 3、逐标的统计；日期 map 倒序，天然满足「最新日期在前」
        Map<LocalDate, List<OptionBothDownUnderlyingDTO>> byDate = new TreeMap<>(Comparator.reverseOrder());
        for (Map.Entry<String, List<BaseOptionDO>> entry : byUnderlying.entrySet()) {
            Map<LocalDate, OptionBothDownUnderlyingDTO> underlyingResult =
                    buildUnderlying(entry.getKey(), entry.getValue(),
                                    underlyingDaysByCode.get(entry.getKey()), upThreshold, downThreshold,
                                    nearMonthLimit);

            for (Map.Entry<LocalDate, OptionBothDownUnderlyingDTO> dateEntry : underlyingResult.entrySet()) {
                byDate.computeIfAbsent(dateEntry.getKey(), k -> new ArrayList<>()).add(dateEntry.getValue());
            }
        }

        // 4、按交易日聚合、排序
        List<OptionBothDownDateDTO> result = new ArrayList<>();
        for (Map.Entry<LocalDate, List<OptionBothDownUnderlyingDTO>> entry : byDate.entrySet()) {

            List<OptionBothDownUnderlyingDTO> underlyingList = entry.getValue();

            underlyingList.sort(Comparator.comparing(ConvertOptionBothDown::matchPct,
                                                     Comparator.nullsLast(Comparator.reverseOrder()))
                                          .thenComparing(OptionBothDownUnderlyingDTO::getUnderlyingCode,
                                                         Comparator.nullsLast(Comparator.naturalOrder())));

            OptionBothDownDateDTO dateDto = new OptionBothDownDateDTO();
            dateDto.setTradeDate(entry.getKey());
            dateDto.setUnderlyingCount(underlyingList.size());
            dateDto.setUnderlyingList(underlyingList);
            result.add(dateDto);
        }

        return result;
    }

    /**
     * 兼容旧调用：不传合约月份期数时默认近1期（当期）
     */
    public static List<OptionBothDownDateDTO> build(List<BaseOptionDO> contractList,
                                                    Map<String, List<KlineDTO>> underlyingBarMap,
                                                    LocalDate startDate,
                                                    LocalDate endDate,
                                                    BigDecimal upThresholdPct,
                                                    BigDecimal downThresholdPct,
                                                    String underlyingDirection) {
        return build(contractList, underlyingBarMap, startDate, endDate,
                     upThresholdPct, downThresholdPct, underlyingDirection, null);
    }


    /**
     * 单个标的：配对 -> 按日统计双跌/双涨占比 -> 按标的涨跌方向与阈值过滤 -> 组装明细
     */
    private static Map<LocalDate, OptionBothDownUnderlyingDTO> buildUnderlying(String underlyingCode,
                                                                               List<BaseOptionDO> contracts,
                                                                               Map<LocalDate, UnderlyingDay> underlyingDays,
                                                                               BigDecimal upThreshold,
                                                                               BigDecimal downThreshold,
                                                                               int nearMonthLimit) {

        Map<Integer, MonthRange> monthRangeMap = monthRanges(contracts);
        Map<LocalDate, List<Integer>> nearMonthsByDate = new HashMap<>();
        for (LocalDate date : underlyingDays.keySet()) {
            List<Integer> months = nearMonths(date, monthRangeMap, nearMonthLimit);
            if (CollectionUtils.isNotEmpty(months)) {
                nearMonthsByDate.put(date, months);
            }
        }


        Map<PairKey, ContractPair> pairMap = new LinkedHashMap<>();
        for (BaseOptionDO contract : contracts) {

            String strikeKey = strikeKey(contract.getStrikePrice());
            if (strikeKey == null) {
                continue;
            }


            PairKey pairKey = new PairKey(contract.getContractMonth(), strikeKey, contract.getMultiplier());
            ContractPair pair = pairMap.computeIfAbsent(pairKey, k -> new ContractPair());
            if ("C".equals(contract.getCallPutType())) {
                if (pair.call == null) {
                    pair.call = contract;
                } else {
                    log.warn("认购/认沽同向 - 重复认购合约，忽略      >>>     underlying : {} , key : {} , code : {}",
                             underlyingCode, pairKey, contract.getCode());
                }
            } else if ("P".equals(contract.getCallPutType())) {
                if (pair.put == null) {
                    pair.put = contract;
                } else {
                    log.warn("认购/认沽同向 - 重复认沽合约，忽略      >>>     underlying : {} , key : {} , code : {}",
                             underlyingCode, pairKey, contract.getCode());
                }
            }
        }


        Map<LocalDate, DayStat> dayStatMap = new HashMap<>();
        for (ContractPair pair : pairMap.values()) {

            if (pair.call == null || pair.put == null) {
                continue;
            }


            Map<LocalDate, OptionBothDownLegDTO> callLegs = legsByDate(pair.call);
            Map<LocalDate, OptionBothDownLegDTO> putLegs = legsByDate(pair.put);

            for (Map.Entry<LocalDate, OptionBothDownLegDTO> callEntry : callLegs.entrySet()) {
                LocalDate date = callEntry.getKey();
                UnderlyingDay underlyingDay = underlyingDays.get(date);
                if (underlyingDay == null) {
                    continue;
                }
                List<Integer> nearMonthList = nearMonthsByDate.get(date);
                if (nearMonthList == null || !nearMonthList.contains(pair.call.getContractMonth())) {
                    continue;
                }
                OptionBothDownLegDTO putLeg = putLegs.get(date);
                if (putLeg == null) {
                    continue;
                }
                OptionBothDownLegDTO callLeg = callEntry.getValue();

                DayStat stat = dayStatMap.computeIfAbsent(date, k -> new DayStat(underlyingDay));
                stat.pairCount++;

                if (isDown(callLeg) && isDown(putLeg)) {
                    stat.bothDownPairCount++;
                    if (DIRECTION_UP.equals(underlyingDay.direction)) {
                        stat.matchedPairList.add(pairDto(pair, callLeg, putLeg));
                    }
                }
                if (isUp(callLeg) && isUp(putLeg)) {
                    stat.bothUpPairCount++;
                    if (DIRECTION_DOWN.equals(underlyingDay.direction)) {
                        stat.matchedPairList.add(pairDto(pair, callLeg, putLeg));
                    }
                }
            }

            // 原始K线DTO只在本次配对中使用，及时释放
            pair.call.setKlineDTOList(null);
            pair.put.setKlineDTOList(null);
        }

        String underlyingName = contracts.stream()
                                         .map(BaseOptionDO::getUnderlyingName)
                                         .filter(StringUtils::hasText)
                                         .findFirst().orElse(null);

        Map<LocalDate, OptionBothDownUnderlyingDTO> result = new HashMap<>();
        for (Map.Entry<LocalDate, DayStat> entry : dayStatMap.entrySet()) {
            DayStat stat = entry.getValue();
            if (stat.pairCount <= 0) {
                continue;
            }

            BigDecimal downRatio = ratio(stat.bothDownPairCount, stat.pairCount);
            BigDecimal upRatio = ratio(stat.bothUpPairCount, stat.pairCount);

            boolean upUnderlyingDay = DIRECTION_UP.equals(stat.underlyingDay.direction);
            BigDecimal matchRatio = upUnderlyingDay ? downRatio : upRatio;
            BigDecimal threshold = upUnderlyingDay ? upThreshold : downThreshold;
            if (matchRatio.compareTo(threshold) <= 0) {
                continue;
            }


            stat.matchedPairList.sort(Comparator
                                              .comparing(OptionBothDownPairDTO::getContractMonth,
                                                         Comparator.nullsLast(Comparator.naturalOrder()))
                                              .thenComparing(OptionBothDownPairDTO::getStrikePrice,
                                                             Comparator.nullsLast(Comparator.naturalOrder())));

            OptionBothDownUnderlyingDTO dto = new OptionBothDownUnderlyingDTO();
            dto.setUnderlyingCode(underlyingCode);
            dto.setUnderlyingName(underlyingName);
            dto.setUnderlyingDirection(stat.underlyingDay.direction);
            dto.setUnderlyingClose(stat.underlyingDay.close);
            dto.setUnderlyingPrevClose(stat.underlyingDay.prevClose);
            dto.setUnderlyingChangePct(stat.underlyingDay.changePct);
            dto.setContractCount(stat.pairCount * 2);
            dto.setPairCount(stat.pairCount);
            dto.setNearMonthList(nearMonthsByDate.get(entry.getKey()));
            dto.setBothDownContractCount(stat.bothDownPairCount * 2);
            dto.setBothDownPairCount(stat.bothDownPairCount);
            dto.setBothDownPct(downRatio.setScale(2, RoundingMode.HALF_UP));
            dto.setBothUpContractCount(stat.bothUpPairCount * 2);
            dto.setBothUpPairCount(stat.bothUpPairCount);
            dto.setBothUpPct(upRatio.setScale(2, RoundingMode.HALF_UP));
            dto.setMatchType(upUnderlyingDay ? MATCH_BOTH_DOWN : MATCH_BOTH_UP);
            dto.setMatchedPairList(stat.matchedPairList);
            result.put(entry.getKey(), dto);
        }

        return result;
    }

    /**
     * 每个到期月份的挂牌区间：该月所有合约最早上市日 ~ 最晚到期日
     */
    private static Map<Integer, MonthRange> monthRanges(List<BaseOptionDO> contracts) {
        Map<Integer, MonthRange> result = new TreeMap<>();
        for (BaseOptionDO contract : contracts) {
            Integer month = contract.getContractMonth();
            LocalDate startDate = contract.getStartDate();
            LocalDate endDate = contract.getEndDate();
            if (month == null || startDate == null || endDate == null) {
                continue;
            }
            MonthRange old = result.get(month);
            if (old == null) {
                result.put(month, new MonthRange(startDate, endDate));
            } else {
                result.put(month, new MonthRange(old.startDate.isBefore(startDate) ? old.startDate : startDate,
                                                 old.endDate.isAfter(endDate) ? old.endDate : endDate));
            }
        }
        return result;
    }

    /**
     * 当日实际挂牌的合约月份（>= 当月），按到期月份升序取前 N 期；
     * 不足 N 期时按实际挂牌月份全部纳入。
     */
    private static List<Integer> nearMonths(LocalDate date,
                                            Map<Integer, MonthRange> monthRangeMap,
                                            int nearMonthLimit) {
        int dateMonth = date.getYear() * 100 + date.getMonthValue();
        List<Integer> result = new ArrayList<>();
        for (Map.Entry<Integer, MonthRange> entry : monthRangeMap.entrySet()) {
            Integer month = entry.getKey();
            MonthRange range = entry.getValue();
            if (month < dateMonth || date.isBefore(range.startDate) || date.isAfter(range.endDate)) {
                continue;
            }
            result.add(month);
            if (result.size() >= nearMonthLimit) {
                break;
            }
        }
        return result;
    }


    /**
     * 标的日K：按日计算涨跌方向（当日收盘 vs 上一根日K收盘）
     */
    private static Map<LocalDate, UnderlyingDay> underlyingDays(List<KlineDTO> barList,
                                                                LocalDate startDate,
                                                                LocalDate endDate,
                                                                String directionFilter) {
        Map<LocalDate, UnderlyingDay> result = new HashMap<>();
        if (barList == null || barList.isEmpty()) {
            return result;
        }

        BigDecimal prevClose = null;
        for (KlineDTO bar : barList) {
            if (bar == null || bar.getDate() == null) {
                continue;
            }
            BigDecimal close = number(bar.getClose(), 4);
            boolean closeValid = close != null && close.signum() > 0;

            if (closeValid && prevClose != null && inRange(bar.getDate(), startDate, endDate)) {
                int cmp = close.compareTo(prevClose);
                if (cmp != 0) {
                    String direction = cmp > 0 ? DIRECTION_UP : DIRECTION_DOWN;
                    if (directionFilter == null || directionFilter.equals(direction)) {
                        BigDecimal changePrice = close.subtract(prevClose).setScale(4, RoundingMode.HALF_UP);
                        BigDecimal changePct = changePrice.multiply(HUNDRED)
                                                          .divide(prevClose, 2, RoundingMode.HALF_UP);
                        result.put(bar.getDate(), new UnderlyingDay(close, prevClose, changePct, direction));
                    }
                }
            }

            if (closeValid) {
                prevClose = close;
            }
        }
        return result;
    }


    /**
     * 单个合约：按日生成基础行情（涨跌幅统一用上一根日K收盘价重算）
     */
    private static Map<LocalDate, OptionBothDownLegDTO> legsByDate(BaseOptionDO contract) {
        Map<LocalDate, OptionBothDownLegDTO> result = new LinkedHashMap<>();

        List<KlineDTO> barList = contract.getKlineDTOList();
        if (CollectionUtils.isEmpty(barList)) {
            return result;
        }


        BigDecimal prevClose = null;
        for (KlineDTO bar : barList) {
            if (bar == null || bar.getDate() == null) {
                continue;
            }

            BigDecimal close = number(bar.getClose(), 4);
            boolean closeValid = close != null && close.signum() > 0;

            if (closeValid) {
                OptionBothDownLegDTO leg = new OptionBothDownLegDTO();
                leg.setCode(contract.getCode());
                leg.setSymbol(contract.getSymbol());
                leg.setName(contract.getName());
                leg.setCallPutType(contract.getCallPutType());
                leg.setMultiplier(contract.getMultiplier());
                leg.setOpen(number(bar.getOpen(), 4));
                leg.setHigh(number(bar.getHigh(), 4));
                leg.setLow(number(bar.getLow(), 4));
                leg.setClose(close);
                leg.setVolume(bar.getVol());
                leg.setAmount(number(bar.getAmo(), 2));

                // 上市首日无前收：保留合约计入分母，但涨跌字段为空、无法判定涨跌
                if (prevClose != null) {
                    BigDecimal changePrice = close.subtract(prevClose).setScale(4, RoundingMode.HALF_UP);
                    leg.setPrevClose(prevClose);
                    leg.setChangePrice(changePrice);
                    leg.setChangePct(changePrice.multiply(HUNDRED).divide(prevClose, 2, RoundingMode.HALF_UP));
                }
                result.put(bar.getDate(), leg);
            }

            if (closeValid) {
                prevClose = close;
            }
        }

        return result;
    }


    private static OptionBothDownPairDTO pairDto(ContractPair pair,
                                                 OptionBothDownLegDTO callLeg,
                                                 OptionBothDownLegDTO putLeg) {

        OptionBothDownPairDTO pairDto = new OptionBothDownPairDTO();
        pairDto.setContractMonth(pair.call.getContractMonth());
        pairDto.setMonthLabel(monthLabel(pair.call.getContractMonth()));
        pairDto.setStrikePrice(pair.call.getStrikePrice());
        pairDto.setCall(callLeg);
        pairDto.setPut(putLeg);
        return pairDto;
    }

    private static boolean usable(BaseOptionDO contract) {
        if (contract == null
                || !StringUtils.hasText(contract.getCode())
                || !StringUtils.hasText(contract.getUnderlyingCode())
                || contract.getContractMonth() == null
                || contract.getStrikePrice() == null
                || !contract.hasKlineData()) {

            return false;
        }

        return "C".equals(contract.getCallPutType()) || "P".equals(contract.getCallPutType());
    }

    private static boolean isDown(OptionBothDownLegDTO leg) {
        return leg != null && leg.getChangePrice() != null && leg.getChangePrice().signum() < 0;
    }

    private static boolean isUp(OptionBothDownLegDTO leg) {
        return leg != null && leg.getChangePrice() != null && leg.getChangePrice().signum() > 0;
    }

    private static boolean inRange(LocalDate date, LocalDate startDate, LocalDate endDate) {
        return (startDate == null || !date.isBefore(startDate))
                && (endDate == null || !date.isAfter(endDate));
    }

    private static BigDecimal ratio(int part, int total) {
        return BigDecimal.valueOf(part).multiply(HUNDRED).divide(BigDecimal.valueOf(total), 6, RoundingMode.HALF_UP);
    }

    private static BigDecimal matchPct(OptionBothDownUnderlyingDTO underlying) {
        return MATCH_BOTH_UP.equals(underlying.getMatchType())
                ? underlying.getBothUpPct() : underlying.getBothDownPct();
    }

    private static String strikeKey(BigDecimal strikePrice) {
        return strikePrice == null ? null : strikePrice.stripTrailingZeros().toPlainString();
    }

    private static String monthLabel(Integer contractMonth) {
        if (contractMonth == null) {
            return null;
        }
        return String.format("%04d-%02d", contractMonth / 100, contractMonth % 100);
    }

    private static BigDecimal number(double value, int scale) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return null;
        }
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP);
    }


    private record PairKey(Integer contractMonth, String strikeKey, Integer multiplier) {
    }

    private record UnderlyingDay(BigDecimal close, BigDecimal prevClose, BigDecimal changePct, String direction) {
    }

    private record MonthRange(LocalDate startDate, LocalDate endDate) {
    }

    private static class ContractPair {
        private BaseOptionDO call;
        private BaseOptionDO put;
    }

    private static class DayStat {
        private final UnderlyingDay underlyingDay;
        private int pairCount;
        private int bothDownPairCount;
        private int bothUpPairCount;
        private final List<OptionBothDownPairDTO> matchedPairList = new ArrayList<>();

        private DayStat(UnderlyingDay underlyingDay) {
            this.underlyingDay = underlyingDay;
        }
    }


}