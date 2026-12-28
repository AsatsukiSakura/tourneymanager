package com.tourneymanager.osu;

import com.tourneymanager.common.ApiException;

public class OsuApiException extends RuntimeException {
    public enum Kind { NOT_CONFIGURED, RATE_LIMITED, UPSTREAM_ERROR, BAD_RESPONSE, NETWORK_ERROR, GAME_IN_PROGRESS }

    private final Kind kind;
    private final int upstreamStatus;

    public OsuApiException(Kind kind, int upstreamStatus, String message) {
        super(message);
        this.kind = kind;
        this.upstreamStatus = upstreamStatus;
    }

    public Kind kind() { return kind; }
    public int upstreamStatus() { return upstreamStatus; }

    public ApiException toApiException() {
        return switch (kind) {
            case GAME_IN_PROGRESS -> ApiException.conflict("MP_GAME_IN_PROGRESS", "MP 房间尚无已结束的对局，请稍后重试");
            case NOT_CONFIGURED -> ApiException.unavailable("OSU_API_NOT_CONFIGURED",
                    "尚未配置 osu! API Client 凭据，无法调用 osu! API；可手工录入成绩与谱面信息");
            case RATE_LIMITED -> ApiException.upstream("OSU_API_RATE_LIMITED", "osu! API 限流，请稍后重试");
            case UPSTREAM_ERROR -> ApiException.upstream("OSU_API_ERROR", "osu! API 返回错误（HTTP " + upstreamStatus + "），请稍后重试");
            case BAD_RESPONSE -> ApiException.upstream("OSU_API_BAD_RESPONSE", "osu! API 响应无法解析");
            case NETWORK_ERROR -> ApiException.unavailable("OSU_API_UNREACHABLE", "无法连接 osu! API，请检查网络后重试");
        };
    }
}
