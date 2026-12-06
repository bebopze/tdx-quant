package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;


/**
 * 期权 BS 回测 - 通用分页响应。
 */
@Data
@Schema(name = "OptionBsPageDTO", description = "期权BS回测-通用分页响应")
public class OptionBsPageDTO<T> {


    @Schema(description = "当前页数据")
    private List<T> list = new ArrayList<>();

    @Schema(description = "总记录数")
    private long total;

    @Schema(description = "当前页码")
    private int page;

    @Schema(description = "每页大小")
    private int size;

    @Schema(description = "总页数")
    private long pages;
}