package com.tourneymanager.auth;

import cn.dev33.satoken.stp.StpUtil;
import com.tourneymanager.config.TourneyProperties;
import com.tourneymanager.osu.OsuApiClient;
import com.tourneymanager.osu.OsuApiException;
import com.tourneymanager.user.User;
import com.tourneymanager.user.UserService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/auth/osu")
@RequiredArgsConstructor
public class OsuOAuthController {
    private final OsuApiClient osuApiClient;
    private final OAuthStateStore stateStore;
    private final AuthCookieService cookieService;
    private final UserService userService;
    private final TourneyProperties properties;

    @GetMapping("/login")
    public ResponseEntity<Void> login(HttpServletResponse response) {
        String state = stateStore.issue();
        String authorizeUrl = osuApiClient.buildAuthorizeUrl(state);
        cookieService.writeStateCookie(response, state);
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(authorizeUrl)).build();
    }

    @GetMapping("/callback")
    public ResponseEntity<Void> callback(@RequestParam(required = false) String code,
                                         @RequestParam(required = false) String state,
                                         @RequestParam(required = false) String error,
                                         @CookieValue(name = AuthCookieService.STATE_COOKIE, required = false) String stateCookie,
                                         HttpServletResponse response) {
        cookieService.clearStateCookie(response);
        if (error != null && !error.isBlank()) {
            return redirectError(response, "OAUTH_DENIED", "osu! 授权被取消或失败");
        }
        // Require both the server-side one-time state and the browser-bound HttpOnly cookie.
        if (state == null || state.isBlank() || stateCookie == null || !state.equals(stateCookie)) {
            throw com.tourneymanager.common.ApiException.badRequest("INVALID_OAUTH_STATE", "登录 state 无效或与当前浏览器不匹配");
        }
        if (!stateStore.consume(state)) {
            throw com.tourneymanager.common.ApiException.badRequest("INVALID_OAUTH_STATE", "登录 state 已过期或已被使用");
        }
        if (code == null || code.isBlank()) {
            throw com.tourneymanager.common.ApiException.badRequest("MISSING_OAUTH_CODE", "缺少授权 code");
        }
        try {
            String accessToken = osuApiClient.exchangeCode(code);
            UserService.OsuProfile profile = osuApiClient.fetchMe(accessToken);
            User user = userService.syncOsuProfile(profile);
            StpUtil.login(user.getOsuUserId());
            cookieService.writeSessionCookie(response, StpUtil.getTokenValue());
            String target = trimTrailingSlash(properties.getFrontendBaseUrl()) + "/auth/callback?status=success";
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(target)).build();
        } catch (OsuApiException ex) {
            return redirectError(response, ex.kind().name(), ex.toApiException().getMessage());
        }
    }

    private ResponseEntity<Void> redirectError(HttpServletResponse response, String code, String message) {
        String target = trimTrailingSlash(properties.getFrontendBaseUrl())
                + "/auth/callback?status=error&code=" + encode(code) + "&message=" + encode(message);
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(target)).build();
    }

    private static String trimTrailingSlash(String value) {
        return value != null && value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
