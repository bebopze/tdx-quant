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
    public OptionBtModels.Underlying benchmark;
    public LocalDate firstOptionDate;
    public LocalDate lastOptionDate;

}