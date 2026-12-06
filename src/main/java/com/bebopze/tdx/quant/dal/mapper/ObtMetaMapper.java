package com.bebopze.tdx.quant.dal.mapper;

import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsUnderlyingMetaDTO;

import java.util.List;

/**
 * <p>
 * 期权BS回测-元数据查询 Mapper 接口
 * </p>
 *
 * @author bebopze
 * @since 2026-11-26
 */
public interface ObtMetaMapper {


    List<OptionBsUnderlyingMetaDTO> listUnderlyings();

}
