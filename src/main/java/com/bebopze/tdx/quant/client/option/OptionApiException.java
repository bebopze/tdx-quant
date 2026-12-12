package com.bebopze.tdx.quant.client.option;

import lombok.Getter;

import java.util.Set;


/**
 * 期权行情 API - 异常
 *
 * <p>
 * 严格按服务端约定处理：{@code retry=false} 绝不重试；{@code err} 用于分类统计/告警。
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Getter
public class OptionApiException extends RuntimeException {


    /**
     * 整批继续跑也没有意义的错误 -> 立即终止
     */
    public static final Set<String> FATAL = Set.of(
            "BAD_KEY",          // 识别码无效
            "NOT_SUBSCRIBED",   // 品类未开通/过期/停用
            "RATE_LIMIT",       // 当日额度用完
            "WINDOW_LIMIT"      // 超出可回溯深度
    );

    /**
     * 「本来就没有」的错误 -> 跳过，不算故障
     */
    public static final Set<String> SKIPPABLE = Set.of(
            "DELISTED",         // 已退市
            "NO_DATA",          // 在市但上游无数据（多为零成交）
            "NOT_RELEASED",     // 当日数据未到发布时点
            "NOT_SUPPORTED",    // 该标的上游无行情源
            "NOT_FOUND",        // newlist 未生成
            "UNKNOWN_CODE",     // 代码写法不识别
            "BAD_PARAM",
            "REPEAT_LIMIT"      // 同参数当日成功取数次数超限（只影响该合约，次日自动归零）
    );


    private final int status;
    private final String err;
    private final Boolean retry;
    private final String rawBody;


    public OptionApiException(int status, String err, Boolean retry, String message, String rawBody) {
        super(message);
        this.status = status;
        this.err = err;
        this.retry = retry;
        this.rawBody = rawBody;
    }


    public boolean fatal() {
        return err != null && FATAL.contains(err);
    }

    public boolean skippable() {
        return err != null && SKIPPABLE.contains(err);
    }

    /**
     * 是否值得重试：服务端 retry=true；未给出时按 5xx 兜底
     */
    public boolean retryable() {
        if (retry != null) {
            return retry;
        }
        return status >= 500;
    }
}
