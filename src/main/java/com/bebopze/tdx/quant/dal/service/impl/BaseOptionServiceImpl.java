package com.bebopze.tdx.quant.dal.service.impl;

import com.bebopze.tdx.quant.common.config.anno.DBLimiter;
import com.bebopze.tdx.quant.common.config.anno.TotalTime;
import com.bebopze.tdx.quant.common.constant.UpdateTypeEnum;
import com.bebopze.tdx.quant.common.util.DateTimeUtil;
import com.bebopze.tdx.quant.common.util.ListUtil;
import com.bebopze.tdx.quant.dal.entity.BaseOptionDO;
import com.bebopze.tdx.quant.dal.mapper.BaseOptionMapper;
import com.bebopze.tdx.quant.dal.service.IBaseOptionService;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.mysql.cj.jdbc.exceptions.MysqlDataTruncation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.sql.SQLIntegrityConstraintViolationException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;


/**
 * <p>
 * 期权-实时行情 服务实现类
 * </p>
 *
 * @author bebopze
 * @since 2026-11-16
 */
@Slf4j
@Service
public class BaseOptionServiceImpl extends ServiceImpl<BaseOptionMapper, BaseOptionDO> implements IBaseOptionService {


    /**
     * 添加手动注入的方法（因为 baseMapper 是 protected）
     *
     * @param mapper
     */
    public void injectMapper(BaseOptionMapper mapper) {
        this.baseMapper = mapper;
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Override
    public List<BaseOptionDO> listOptionInDate(LocalDate date) {
        return listOptionInDate(date, null);
    }

    @Override
    public List<BaseOptionDO> listOptionInDate(LocalDate date, String underlyingCode) {
        return baseMapper.listSimpleInDate(date, StringUtils.hasText(underlyingCode) ? underlyingCode.trim() : null);
    }


    @Override
    public Map<String, String> klineHisMapInDate(LocalDate date, String underlyingCode) {

        List<BaseOptionDO> klineList = baseMapper.listKlineHisInDate(date,
                                                                     StringUtils.hasText(underlyingCode) ? underlyingCode.trim() : null);

        Map<String, String> code_kline_map = new HashMap<>(Math.max(16, klineList.size() * 2));
        for (BaseOptionDO entity : klineList) {
            if (entity.getCode() == null || !entity.hasKlineData()) {
                continue;
            }
            code_kline_map.put(entity.getCode(), entity.getKlineHisStr());
        }

        return code_kline_map;
    }

    @Override
    public List<BaseOptionDO> listKlineHisForDateRange(LocalDate startDate, LocalDate endDate) {
        return baseMapper.listKlineHisForDateRange(startDate, endDate);
    }


    @Override
    public String getUnderlyingName(String underlyingCode) {
        return StringUtils.hasText(underlyingCode) ? baseMapper.getUnderlyingName(underlyingCode.trim()) : null;
    }


    @Override
    public Long getIdByCode(String code) {
        return baseMapper.getIdByCode(code);
    }

    @Override
    public BaseOptionDO getByCode(String code) {
        return baseMapper.getByCode(code);
    }

    @Override
    public BaseOptionDO last() {
        return baseMapper.last();
    }


    @TotalTime
    @Override
    public List<BaseOptionDO> listAll(UpdateTypeEnum updateTypeEnum) {

        // 合约月份（默认 HIS -> 全量[ >=0 ]）
        int contractMonth = 0;


        // 近N日更新（默认 近500日）
        if (updateTypeEnum == UpdateTypeEnum.N_DAY) {

            // 500交易日前 + 往前1个月（确保覆盖）
            LocalDate nd = LocalDate.now().minusDays((long) updateTypeEnum.days / 250 * 390).minusMonths(1);
            // 合约月份（202501） =  202500 + 01
            contractMonth = nd.getYear() * 100 + nd.getMonthValue();
        }


        return baseMapper.listByContractMonthFrom(contractMonth);
    }


    @Override
    public List<BaseOptionDO> listAllSimple() {
        return baseMapper.listAllSimple();
    }

    @Override
    public List<BaseOptionDO> listSimpleByKeyword(String keyword) {
        return baseMapper.listSimpleByKeyword(keyword);
    }


    @Override
    public Map<String, Long> codeIdMap() {

        List<BaseOptionDO> entityList = baseMapper.listAllSimple();


        Map<String, Long> code_id_map = entityList.stream()
                                                  .collect(Collectors.toMap(
                                                          BaseOptionDO::getCode,
                                                          BaseOptionDO::getId,

                                                          (existingKey, newKey) -> existingKey  // 合并函数：处理重复键（保留旧值）
                                                  ));

        return code_id_map;
    }


    @Override
    public Map<String, Long> codeIdMapNotExpired() {


        List<BaseOptionDO> entityList = baseMapper.listAllSimple();


        LocalDate date = LocalDate.now();
        Map<String, Long> code_id_map = entityList.stream()
                                                  .filter(e -> {
                                                      // 未过期：start_date  <=  date  <=  end_date
                                                      return e.getStartDate() != null && e.getEndDate() != null
                                                              && DateTimeUtil.between(date, e.getStartDate(), e.getEndDate());
                                                  })
                                                  .collect(Collectors.toMap(
                                                          BaseOptionDO::getCode,
                                                          BaseOptionDO::getId,

                                                          (existingKey, newKey) -> existingKey  // 合并函数：处理重复键（保留旧值）
                                                  ));

        return code_id_map;
    }


    // -----------------------------------------------------------------------------------------------------------------


    @DBLimiter(12)
    @Retryable(
            retryFor = {Exception.class},
            maxAttempts = 5,   // 重试次数
            backoff = @Backoff(delay = 5000, multiplier = 2, random = true, maxDelay = 30000),   // 最大30秒延迟
            noRetryFor = {IllegalArgumentException.class, IllegalStateException.class,
                    MysqlDataTruncation.class, SQLIntegrityConstraintViolationException.class}   // 排除业务异常
    )
    @Override
    public boolean updateById(BaseOptionDO entity) {
        return super.updateById(entity);
    }


    @TotalTime
    @DBLimiter(1)
    @Transactional(rollbackFor = Exception.class)
    @Retryable(
            retryFor = {Exception.class},
            maxAttempts = 5,   // 重试次数
            backoff = @Backoff(delay = 5000, multiplier = 2, random = true, maxDelay = 30000),   // 最大30秒延迟
            noRetryFor = {IllegalArgumentException.class, IllegalStateException.class,
                    MysqlDataTruncation.class, SQLIntegrityConstraintViolationException.class}   // 排除业务异常
    )
    public int batchInsert(List<BaseOptionDO> list) {
        log.info("batchInsert     >>>     size : {}", ListUtil.size(list));


        int batchSize = 1000;
        if (list == null || list.isEmpty()) {
            return 0;
        }


        int count = 0;
        int size = list.size();

        for (int i = 0; i < size; i += batchSize) {
            int end = Math.min(i + batchSize, size);
            List<BaseOptionDO> sub = list.subList(i, end);

            count += baseMapper.batchInsert(sub);
        }


        return count;
    }


    @TotalTime
    @DBLimiter(1)
    @Transactional(rollbackFor = Exception.class)
    @Retryable(
            retryFor = {Exception.class},
            maxAttempts = 5,   // 重试次数
            backoff = @Backoff(delay = 5000, multiplier = 2, random = true, maxDelay = 30000),   // 最大30秒延迟
            noRetryFor = {IllegalArgumentException.class, IllegalStateException.class,
                    MysqlDataTruncation.class, SQLIntegrityConstraintViolationException.class}   // 排除业务异常
    )
    public int batchInsertOrUpdate(List<BaseOptionDO> list) {
        log.info("batchInsertOrUpdate     >>>     size : {}", ListUtil.size(list));

        return saveOrUpdateBatch(list);
    }


    @TotalTime
    @DBLimiter(1)
    @Transactional(rollbackFor = Exception.class)
    public int saveOrUpdateBatch(List<BaseOptionDO> list) {
        if (list == null || list.isEmpty()) {
            return 0;
        }


        List<BaseOptionDO> insert_list = list.stream().filter(e -> e.getId() == null).toList();
        List<BaseOptionDO> update_list = list.stream().filter(e -> e.getId() != null).toList();


        long s1 = System.currentTimeMillis();
        batchInsert(insert_list);
        log.info("insert_list - batchInsert     >>>     insert_size : {} , totalTime : {}", insert_list.size(), DateTimeUtil.formatNow2Hms(s1));


        long s2 = System.currentTimeMillis();
        baseMapper.updateById(update_list);
        log.info("update_list - updateById     >>>     update_size : {} , totalTime : {}", update_list.size(), DateTimeUtil.formatNow2Hms(s2));


        return list.size();
    }


    // -----------------------------------------------------------------------------------------------------------------


    @TotalTime
    @Override
    public int delAllKlineExtData() {

        int count = baseMapper.delAllKlineExtData();
        log.info("delAllKlineExtData - block     >>>     count : {}", count);

        return count;
    }


}
