package com.bebopze.tdx.quant.optionbs;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;


/**
 * 期权回测 输入数据（内存）
 *
 * @author bebopze
 * @date 2026/12/7
 */
public class OptionBtData {


    public List<LocalDate> calendar = new ArrayList<>();
    public Map<String, OptionBtModels.Underlying> underlyings = new LinkedHashMap<>();
    public Map<String, List<OptionBtModels.Contract>> contracts = new LinkedHashMap<>();
    public TreeMap<LocalDate, Integer> statusByDate = new TreeMap<>();


    /**
     * 大盘牛熊：1-牛市；2-熊市；
     */
    public TreeMap<LocalDate, Integer> bullBearByDate = new TreeMap<>();
    public TreeMap<LocalDate, OptionBtModels.Signal> signalMeta = new TreeMap<>();
    /**
     * 仅当信号日期偏移/随机压力路径启用时非空：按生效日期排序的规范化顶底事件。
     * 包含开始日前的最后一个事件（用于初始化信号状态）和区间内将触发的事件；
     * 不含区间后事件。为 null 时引擎走原来的“原始日状态序列 + 首次跃迁”路径。
     */
    public List<OptionBtModels.Signal> signalTimeline;
    /**
     * 生效日期早于回测开始日的最后一个规范化事件，仅用于初始化开始日信号状态；
     * 不产生开始日前交易，也不写入任务的信号事件结果。
     */
    public OptionBtModels.Signal initialSignal;
    public OptionBtModels.Underlying benchmark;
    public LocalDate firstOptionDate;
    public LocalDate lastOptionDate;

}