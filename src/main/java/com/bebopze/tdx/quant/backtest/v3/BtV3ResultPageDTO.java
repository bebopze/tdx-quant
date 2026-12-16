package com.bebopze.tdx.quant.backtest.v3;

import lombok.Data;

import java.util.List;

@Data
public class BtV3ResultPageDTO {

    private long total;
    private int page;
    private int size;
    private int pages;
    private List<BtV3ResultDTO> list;
    /**
     * 关键词为空结果时的可解释原因。
     */
    private String message;
}