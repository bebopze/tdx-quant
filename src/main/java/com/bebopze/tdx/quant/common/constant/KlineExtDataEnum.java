package com.bebopze.tdx.quant.common.constant;

import lombok.AllArgsConstructor;
import lombok.Getter;


/**
 * KlineExtDataEnum
 *
 * @author: bebopze
 * @date: 2026/12/30
 */
@Getter
@AllArgsConstructor
public enum KlineExtDataEnum {


    KLINE(1, "kline"),

    EXT_DATA(2, "ext_data"),

    ALL(3, "kline + ext_data"),


    ;


    private final Integer type;

    private final String desc;


    public static String getDescByType(Integer type) {
        for (KlineExtDataEnum value : KlineExtDataEnum.values()) {
            if (value.type.equals(type)) {
                return value.desc;
            }
        }
        return null;
    }


}