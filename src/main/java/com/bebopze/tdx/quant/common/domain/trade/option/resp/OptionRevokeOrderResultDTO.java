package com.bebopze.tdx.quant.common.domain.trade.option.resp;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.google.common.collect.Lists;
import lombok.Data;
import org.apache.commons.collections4.CollectionUtils;

import java.util.List;


/**
 * ETF期权 - 撤单结果
 *
 * @author: bebopze
 * @date: 2026/11/11
 */
@Data
public class OptionRevokeOrderResultDTO {


    // 合同编号
    private String Htxh;
    // 交易所（05-深交所；15-上交所；）
    private String Jybk;
    // 委托价格
    private String Wtjg;
    // 委托ph
    private String Wtph;
    // 委托数量
    private int Wtsl;
    // 交易类型（400-买入开仓；401-卖出平仓；402-卖出开仓；403-买入平仓；）
    private String Zqyw;
    // 报价方式
    private String Zqywxw;


    // --------------------------------


    // 0：成功；-1：失败；
    private int Errcode;
    // 失败原因
    private String Errmsg;
    private String Id;
    // 成功撤单数量
    private int Recsum;
    private int Type;


    // -------------------------------- 自定义字段


    /**
     * 撤单结果：true-成功；false-失败；
     */
    private boolean suc;


    // -----------------------------------------------------------------------------------------------------------------


    // [
    //  {
    //    "Data": [
    //      {
    //        "Htxh": "9000020953",
    //        "Jybk": "15",
    //        "Wtjg": "0.0001",
    //        "Wtph": "20",
    //        "Wtsl": "1",
    //        "Zqyw": "400",
    //        "Zqywxw": "130"
    //      }
    //    ],
    //    "Errcode": 0,
    //    "Errmsg":"CODE:309164,MSG:重复撤单",
    //    "Id": -1,
    //    "Recsum": 1,
    //    "Type": 30012
    //  }
    // ]


    //  [
    //    {
    //      "Data": [],
    //      "Errcode": -1,
    //      "Errmsg": "CODE:309129,MSG:交易所暂不支持",
    //      "Id": -1,
    //      "Recsum": 0,
    //      "Type": 30012
    //    },
    //    {
    //      "Data": [],
    //      "Errcode": -1,
    //      "Errmsg": "CODE:309129,MSG:交易所暂不支持",
    //      "Id": -1,
    //      "Recsum": 0,
    //      "Type": 30012
    //    }
    //  ]


    /**
     * result_Data_arr   ->   平铺
     *
     * @param data
     * @param formData
     * @return
     */
    public static List<OptionRevokeOrderResultDTO> convert(JSONArray data, JSONObject formData) {


        List<OptionRevokeOrderResultDTO> dtoList = Lists.newArrayList();


        // formData : {"wtbhs":"15-9000018751,15-9000018752"}
        String[] wtbh_arr = formData.getString("wtbhs").split(",");


        for (int i = 0; i < data.size(); i++) {
            JSONObject json = data.getJSONObject(i);


            // 券商可能返回 Data=[]（例如：交易所暂不支持/重复撤单/无有效委托）
            // 此时仍必须保留 Errcode/Errmsg/Recsum，且 getJSONObject(0) 直接越界
            JSONArray e_data_arr = json.getJSONArray("Data");


            // result_Data_arr   ->   平铺
            OptionRevokeOrderResultDTO dto = new OptionRevokeOrderResultDTO();


            dto.setErrcode(json.getInteger("Errcode"));
            dto.setErrmsg(json.getString("Errmsg"));
            dto.setId(json.getString("Id"));
            dto.setRecsum(json.getInteger("Recsum"));
            dto.setType(json.getInteger("Type"));


            if (CollectionUtils.isNotEmpty(e_data_arr)) {
                JSONObject e_data = e_data_arr.getJSONObject(0);

                dto.setHtxh(e_data.getString("Htxh"));
                dto.setJybk(e_data.getString("Jybk"));
                dto.setWtjg(e_data.getString("Wtjg"));
                dto.setWtph(e_data.getString("Wtph"));
                dto.setWtsl(e_data.getInteger("Wtsl"));
                dto.setZqyw(e_data.getString("Zqyw"));
                dto.setZqywxw(e_data.getString("Zqywxw"));

            } else {

                // 15-9000018752
                String[] arr = wtbh_arr[i].split("-");

                dto.setJybk(arr[0]);
                dto.setHtxh(arr[1]);
            }


            // 撤单结果：true-成功；false-失败；
            dto.setSuc(dto.getErrcode() == 0);


            dtoList.add(dto);
        }


        return dtoList;
    }

}