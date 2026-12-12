package com.bebopze.tdx.quant.client.option;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.bebopze.tdx.quant.common.config.OptionDailyUpdateProperties;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionNewContractDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionUniverseItemDTO;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;


/**
 * 期权行情 API 客户端（客户 C237 · 小枢数据）
 *
 * <p>
 * 只用 JDK HttpClient，零第三方依赖；严格按服务端说明处理：
 * <ul>
 *     <li>4xx 先看 {@code retry}，false 直接跳过、不 sleep 重试；</li>
 *     <li>单码超时 10 秒，超时记失败并继续下一个；</li>
 *     <li>支持 gzip（Accept-Encoding: gzip）；</li>
 *     <li>识别码只走请求参数，日志不打印完整 URL。</li>
 * </ul>
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Slf4j
@Component
public class OptionMarketDataAPI {


    private static final String PATH_BARS = "/v1/bars";
    private static final String PATH_UNIVERSE = "/v1/universe";
    private static final String PATH_NEWLIST = "/v1/newlist";

    private static final String USER_AGENT = "tdx-quant-option-daily/1.0";


    private final OptionDailyUpdateProperties props;

    private final HttpClient httpClient;


    public OptionMarketDataAPI(OptionDailyUpdateProperties props) {
        this.props = props;
        this.httpClient = HttpClient.newBuilder()
                                    .connectTimeout(Duration.ofSeconds(5))
                                    .followRedirects(HttpClient.Redirect.NORMAL)
                                    .build();
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 取单合约日线（返回 CSV 原文 + 响应头）
     *
     * @param code 取数代码
     * @param days 交易日窗口（1 ~ 20）
     */
    public BarsResponse fetchDailyBars(String code, int days) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("code", code);
        params.put("freq", "1d");
        params.put("days", String.valueOf(clampDays(days)));

        RawResponse resp = get(PATH_BARS, params);

        BarsResponse bars = new BarsResponse();
        bars.setCsv(new String(resp.body, StandardCharsets.UTF_8));
        bars.setHeaders(resp.headers);
        return bars;
    }


    /**
     * 标准包就绪状态（JSON）
     */
    public JSONObject packStatus() {
        RawResponse resp = get("/v1/pack/status", null, 30);
        return JSON.parseObject(new String(resp.body, StandardCharsets.UTF_8));
    }


    /**
     * 标准包预检（JSON）
     */
    public JSONObject packCheck(String cat, int days) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("cat", cat);
        params.put("freq", "1d");
        params.put("days", String.valueOf(Math.max(1, Math.min(20, days))));
        RawResponse resp = get("/v1/pack/check", params, 120);
        return JSON.parseObject(new String(resp.body, StandardCharsets.UTF_8));
    }


    public JSONObject packCheck(String cat, String from, String to) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("cat", cat);
        params.put("freq", "1d");
        params.put("from", from);
        params.put("to", to);
        RawResponse resp = get("/v1/pack/check", params, 120);
        return JSON.parseObject(new String(resp.body, StandardCharsets.UTF_8));
    }


    /**
     * 下载标准包 ZIP 原始字节（不做任何改写）
     */
    public RawResponse downloadPack(String cat, int days, int timeoutSeconds) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("cat", cat);
        params.put("freq", "1d");
        params.put("days", String.valueOf(Math.max(1, Math.min(20, days))));
        return get("/v1/pack", params, timeoutSeconds);
    }


    public RawResponse downloadPack(String cat, String from, String to, int timeoutSeconds) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("cat", cat);
        params.put("freq", "1d");
        params.put("from", from);
        params.put("to", to);
        return get("/v1/pack", params, timeoutSeconds);
    }


    /**
     * 全量可获取合约（不计取数额度）
     *
     * @param type 品类：期权
     */
    public List<OptionUniverseItemDTO> fetchUniverse(String type) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("type", type);

        RawResponse resp = get(PATH_UNIVERSE, params);

        JSONObject root = JSON.parseObject(new String(resp.body, StandardCharsets.UTF_8));
        JSONArray list = root == null ? null : root.getJSONArray("清单");
        if (list == null) {
            return new ArrayList<>();
        }

        List<OptionUniverseItemDTO> result = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            JSONObject o = list.getJSONObject(i);
            if (o == null) {
                continue;
            }

            OptionUniverseItemDTO item = new OptionUniverseItemDTO();
            item.setExchange(normalizeExchange(o.getString("交易所")));
            item.setContractCode(o.getString("合约代码"));
            item.setShortName(o.getString("合约简称"));
            item.setCode(o.getString("取数代码"));
            item.setStatus(o.getString("数据状态"));
            if (StringUtils.isNotBlank(item.getCode())) {
                result.add(item);
            }
        }
        return result;
    }


    /**
     * 某日新上市合约（不计取数额度）
     *
     * <p>未生成（10:00 前 / 非交易日 / 当日无新上市）返回空列表，不视为故障。</p>
     *
     * @param date 交易日
     */
    public List<OptionNewContractDTO> fetchNewList(LocalDate date) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("type", "期权");
        params.put("date", date.toString());

        RawResponse resp;
        try {
            resp = get(PATH_NEWLIST, params);
        } catch (OptionApiException e) {
            if ("NOT_FOUND".equals(e.getErr()) || e.getStatus() == 404) {
                return new ArrayList<>();
            }
            throw e;
        }

        JSONObject root = JSON.parseObject(new String(resp.body, StandardCharsets.UTF_8));
        JSONArray list = root == null ? null : root.getJSONArray("清单");
        if (list == null) {
            return new ArrayList<>();
        }

        List<OptionNewContractDTO> result = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            JSONObject o = list.getJSONObject(i);
            if (o == null) {
                continue;
            }

            OptionNewContractDTO dto = new OptionNewContractDTO();
            dto.setExchange(normalizeExchange(o.getString("交易所")));
            dto.setContractCode(o.getString("合约代码"));
            dto.setCode(o.getString("取数代码"));
            dto.setShortName(o.getString("合约简称"));
            dto.setListDate(parseDate(o.getString("上市日")));
            dto.setLastTradingDay(parseDate(o.getString("最后交易日")));
            dto.setUnderlyingCode(blankToNull(o.getString("标的代码")));
            dto.setUnderlyingName(blankToNull(o.getString("标的名称")));
            dto.setExpiryDate(parseDate(o.getString("到期日")));
            dto.setCallPut(blankToNull(o.getString("认购认沽")));
            dto.setExerciseStyle(blankToNull(o.getString("行权方式")));
            dto.setStrike(parseDecimal(o.getString("行权价")));
            dto.setContractUnit(parseInteger(o.getString("合约单位")));
            if (StringUtils.isNotBlank(dto.getCode())) {
                result.add(dto);
            }
        }
        return result;
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * GET 请求（自动 gzip 解压 + 统一错误解析）
     */
    private RawResponse get(String path, Map<String, String> params) {
        return get(path, params, Math.max(1, props.getTimeoutSeconds()));
    }


    private RawResponse get(String path, Map<String, String> params, int timeoutSeconds) {

        String key = props.getKey();
        if (StringUtils.isBlank(key)) {
            throw new OptionApiException(0, "BAD_KEY", false, "期权行情 API 识别码未配置（option.daily-update.key）", null);
        }

        String url = buildUrl(path, params);

        HttpRequest request = HttpRequest.newBuilder()
                                         .uri(URI.create(url))
                                         .timeout(Duration.ofSeconds(Math.max(1, timeoutSeconds)))
                                         .header("Accept-Encoding", "gzip")
                                         .header("User-Agent", USER_AGENT)
                                         .GET()
                                         .build();

        HttpResponse<byte[]> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            // 网络异常：可按可重试处理
            throw new OptionApiException(0, "IO_ERROR", true, "请求失败: " + e.getMessage(), null);
        }

        byte[] body = decodeBody(response);
        Map<String, String> headers = headers(response);

        int status = response.statusCode();
        if (status == 200) {
            return new RawResponse(status, body, headers);
        }

        // ------------------------------ 错误响应：解析 err / retry / 错误

        String err = "HTTP_" + status;
        Boolean retry = null;
        String message = "HTTP " + status;

        try {
            JSONObject json = JSON.parseObject(new String(body, StandardCharsets.UTF_8));
            if (json != null) {
                err = StringUtils.defaultIfBlank(json.getString("err"), err);
                retry = json.getBoolean("retry");
                message = StringUtils.defaultIfBlank(json.getString("错误"), message);
                if (StringUtils.isNotBlank(json.getString("建议"))) {
                    message = message + "（建议：" + json.getString("建议") + "）";
                }
            }
        } catch (Exception ignore) {
            // 非 JSON 错误体，按 HTTP 码兜底
        }

        throw new OptionApiException(status, err, retry, message, new String(body, StandardCharsets.UTF_8));
    }


    private String buildUrl(String path, Map<String, String> params) {
        StringBuilder url = new StringBuilder(StringUtils.removeEnd(props.getBaseUrl(), "/")).append(path).append('?');
        url.append("key=").append(encode(props.getKey()));
        if (params != null) {
            for (Map.Entry<String, String> e : params.entrySet()) {
                if (e.getValue() == null) {
                    continue;
                }
                url.append('&').append(encode(e.getKey())).append('=').append(encode(e.getValue()));
            }
        }
        return url.toString();
    }

    private static String encode(String val) {
        return URLEncoder.encode(val, StandardCharsets.UTF_8);
    }


    private static byte[] decodeBody(HttpResponse<byte[]> response) {
        byte[] raw = response.body();
        if (raw == null) {
            return new byte[0];
        }

        String encoding = response.headers().firstValue("Content-Encoding").orElse("");
        if (encoding.toLowerCase().contains("gzip")) {
            try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(raw));
                 ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, raw.length * 4))) {
                gzip.transferTo(out);
                return out.toByteArray();
            } catch (IOException e) {
                log.warn("期权行情 API - gzip 解压失败，按原文返回: {}", e.getMessage());
            }
        }
        return raw;
    }

    private static Map<String, String> headers(HttpResponse<?> response) {
        Map<String, String> map = new LinkedHashMap<>();
        response.headers().map().forEach((k, v) -> {
            if (v != null && !v.isEmpty()) {
                map.put(k, v.get(0));
            }
        });
        return map;
    }


    // -----------------------------------------------------------------------------------------------------------------


    private static int clampDays(int days) {
        return Math.max(1, Math.min(20, days));
    }

    private static String normalizeExchange(String exchange) {
        if (exchange == null) {
            return null;
        }
        return switch (exchange.trim()) {
            case "上海证券交易所" -> "上交所";
            case "深圳证券交易所" -> "深交所";
            case "中国金融期货交易所" -> "中金所";
            default -> exchange.trim();
        };
    }

    private static LocalDate parseDate(String val) {
        return StringUtils.isBlank(val) ? null : LocalDate.parse(val.trim());
    }

    private static java.math.BigDecimal parseDecimal(String val) {
        try {
            return StringUtils.isBlank(val) ? null : new java.math.BigDecimal(val.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseInteger(String val) {
        try {
            return StringUtils.isBlank(val) ? null : Integer.valueOf(val.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String blankToNull(String val) {
        return StringUtils.isBlank(val) ? null : val.trim();
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Data
    public static class RawResponse {
        private final int status;
        private final byte[] body;
        private final Map<String, String> headers;
    }


    /**
     * 日线响应：CSV 原文 + 响应头（额度/新鲜度/是否放行）
     */
    @Data
    public static class BarsResponse {

        private String csv;

        private Map<String, String> headers;

        public String header(String name) {
            if (headers == null || name == null) {
                return null;
            }
            String val = headers.get(name);
            if (val != null) {
                return val;
            }
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey().equalsIgnoreCase(name)) {
                    return e.getValue();
                }
            }
            return null;
        }
    }
}
