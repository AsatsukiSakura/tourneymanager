package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.config.TourneyProperties;
import com.tourneymanager.support.ApiTestBase;
import com.tourneymanager.support.OsuStubServer;
import com.tourneymanager.support.OsuStubServer.StubResponse;
import com.tourneymanager.user.UserMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** osu! OAuth login via Sa-Token against a local stub of osu.ppy.sh. */
class OsuLoginTest extends ApiTestBase {
    private static final OsuStubServer STUB = new OsuStubServer();
    private static final String ME = """
            {"id":7562902,"username":"mrekk","avatar_url":"https://a.ppy.sh/7562902","country_code":"AU",
             "statistics":{"pp":26000.5,"global_rank":1}}
            """;

    @DynamicPropertySource
    static void osuProperties(DynamicPropertyRegistry registry) {
        registry.add("tourney.osu.client-id", () -> "4242");
        registry.add("tourney.osu.client-secret", () -> "stub-secret");
        registry.add("tourney.osu.redirect-uri", () -> "http://127.0.0.1:8080/api/auth/osu/callback");
        registry.add("tourney.osu.authorize-url", () -> STUB.baseUrl() + "/oauth/authorize");
        registry.add("tourney.osu.token-url", () -> STUB.baseUrl() + "/oauth/token");
        registry.add("tourney.osu.api-base-url", () -> STUB.baseUrl() + "/api/v2");
        registry.add("tourney.frontend-base-url", () -> "http://127.0.0.1:5173");
    }

    @Autowired
    UserMapper userMapper;

    @AfterAll
    static void stopStub() {
        STUB.close();
    }

    @BeforeEach
    void stubOsu() {
        STUB.reset();
        STUB.setDefault("/oauth/token", StubResponse.json(200, "{\"access_token\":\"user-token\",\"expires_in\":86400}"));
        STUB.setDefault("/api/v2/me/osu", StubResponse.json(200, ME));
    }

    /** Starts a login and returns the issued state (from both the redirect URL and the HttpOnly cookie). */
    private String startLogin() throws Exception {
        MockHttpServletResponse response = mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/login"))
                .andExpect(status().isFound()).andReturn().getResponse();
        URI location = URI.create(response.getHeader("Location"));
        assertThat(location.toString()).startsWith(STUB.baseUrl() + "/oauth/authorize");
        Map<String, String> query = Arrays.stream(location.getRawQuery().split("&"))
                .map(p -> p.split("=", 2))
                .collect(Collectors.toMap(p -> p[0], p -> URLDecoder.decode(p[1], StandardCharsets.UTF_8)));
        assertThat(query).containsEntry("client_id", "4242").containsEntry("scope", "identify")
                .containsEntry("response_type", "code");
        String state = query.get("state");
        assertThat(state).hasSizeGreaterThanOrEqualTo(40);
        Cookie stateCookie = response.getCookie("osu_oauth_state");
        assertThat(stateCookie).isNotNull();
        assertThat(stateCookie.getValue()).isEqualTo(state);
        assertThat(stateCookie.isHttpOnly()).isTrue();
        List<String> setCookies = response.getHeaders("Set-Cookie");
        assertThat(setCookies).anyMatch(c -> c.startsWith("osu_oauth_state=") && c.contains("SameSite=Lax") && c.contains("HttpOnly"));
        return state;
    }

    @Test
    void successfulCallbackSyncsProfileAndCreatesSession() throws Exception {
        String state = startLogin();
        MockHttpServletResponse callback = mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/callback")
                        .param("code", "auth-code").param("state", state)
                        .cookie(new Cookie("osu_oauth_state", state)))
                .andExpect(status().isFound()).andReturn().getResponse();
        assertThat(callback.getHeader("Location")).isEqualTo("http://127.0.0.1:5173/auth/callback?status=success");
        List<String> setCookies = callback.getHeaders("Set-Cookie");
        String sessionCookie = setCookies.stream().filter(c -> c.startsWith("satoken=")).findFirst().orElseThrow();
        assertThat(sessionCookie).contains("HttpOnly").contains("SameSite=Lax");
        String token = sessionCookie.substring("satoken=".length(), sessionCookie.indexOf(';'));

        // Authorization code exchange used the configured client and redirect URI.
        assertThat(STUB.requests()).anyMatch(r -> r.path().equals("/oauth/token")
                && r.body().contains("grant_type=authorization_code") && r.body().contains("code=auth-code"));
        assertThat(STUB.requests()).anyMatch(r -> r.path().equals("/api/v2/me/osu")
                && "Bearer user-token".equals(r.authorization()));

        JsonNode me = body(get("/api/auth/me", token).andExpect(status().isOk()));
        assertThat(me.get("authenticated").asBoolean()).isTrue();
        assertThat(me.at("/user/osuUserId").asLong()).isEqualTo(7562902L);
        assertThat(me.at("/user/username").asText()).isEqualTo("mrekk");
        assertThat(me.at("/user/globalRank").asInt()).isEqualTo(1);
        assertThat(me.get("osuLoginConfigured").asBoolean()).isTrue();
        assertThat(me.get("devAuthEnabled").asBoolean()).isFalse();
        assertThat(userMapper.findByOsuUserId(7562902L)).get()
                .satisfies(u -> assertThat(u.getCountryCode()).isEqualTo("AU"));

        // A second login refreshes the stored profile instead of duplicating the user.
        STUB.setDefault("/api/v2/me/osu", StubResponse.json(200, ME.replace("mrekk", "mrekk_renamed")));
        String second = startLogin();
        mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/callback").param("code", "c2").param("state", second)
                .cookie(new Cookie("osu_oauth_state", second))).andExpect(status().isFound());
        assertThat(userMapper.findByOsuUserId(7562902L).orElseThrow().getUsername()).isEqualTo("mrekk_renamed");
    }

    @Test
    void stateIsSingleUseAndCannotBeReplayed() throws Exception {
        String state = startLogin();
        mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/callback").param("code", "c").param("state", state)
                .cookie(new Cookie("osu_oauth_state", state))).andExpect(status().isFound());
        mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/callback").param("code", "c").param("state", state)
                        .cookie(new Cookie("osu_oauth_state", state)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OAUTH_STATE"));
    }

    @Test
    void forgedStateIsRejectedEvenWithMatchingCookie() throws Exception {
        startLogin();
        mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/callback").param("code", "c").param("state", "forged-state-value")
                        .cookie(new Cookie("osu_oauth_state", "forged-state-value")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OAUTH_STATE"));
        assertThat(STUB.hits("/oauth/token")).isZero();
    }

    @Test
    void stateMustMatchBrowserCookie() throws Exception {
        String state = startLogin();
        // Missing cookie: a valid state replayed from another browser is refused.
        mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/callback").param("code", "c").param("state", state))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_OAUTH_STATE"));
        // Mismatched cookie.
        String other = startLogin();
        mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/callback").param("code", "c").param("state", state)
                        .cookie(new Cookie("osu_oauth_state", other)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_OAUTH_STATE"));
        // Missing state parameter.
        mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/callback").param("code", "c").cookie(new Cookie("osu_oauth_state", state)))
                .andExpect(status().isBadRequest());
        assertThat(STUB.hits("/oauth/token")).isZero();
    }

    @Test
    void missingCodeIsRejectedAfterStateCheck() throws Exception {
        String state = startLogin();
        mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/callback").param("state", state).cookie(new Cookie("osu_oauth_state", state)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MISSING_OAUTH_CODE"));
    }

    @Test
    void userDenialRedirectsToFrontendWithError() throws Exception {
        String location = mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/callback").param("error", "access_denied"))
                .andExpect(status().isFound()).andReturn().getResponse().getHeader("Location");
        assertThat(location).startsWith("http://127.0.0.1:5173/auth/callback?status=error&code=OAUTH_DENIED");
    }

    @Test
    void upstreamFailureRedirectsWithoutCreatingSession() throws Exception {
        STUB.setDefault("/oauth/token", StubResponse.json(500, "{}"));
        String state = startLogin();
        MockHttpServletResponse response = mvc.perform(MockMvcRequestBuilders.get("/api/auth/osu/callback").param("code", "c")
                        .param("state", state).cookie(new Cookie("osu_oauth_state", state)))
                .andExpect(status().isFound()).andReturn().getResponse();
        assertThat(response.getHeader("Location")).contains("status=error").contains("code=UPSTREAM_ERROR");
        assertThat(response.getHeaders("Set-Cookie")).noneMatch(c -> c.startsWith("satoken=") && !c.startsWith("satoken=;"));
    }

    @Test
    void logoutEndsSessionAndIsIdempotent() throws Exception {
        String token = login(31337L);
        get("/api/auth/me", token).andExpect(jsonPath("$.authenticated").value(true));
        MockHttpServletResponse response = mvc.perform(MockMvcRequestBuilders.post("/api/auth/logout").header("satoken", token))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getHeaders("Set-Cookie")).anyMatch(c -> c.startsWith("satoken=") && c.contains("Max-Age=0"));
        get("/api/auth/me", token).andExpect(jsonPath("$.authenticated").value(false));
        mvc.perform(MockMvcRequestBuilders.post("/api/auth/logout")).andExpect(status().isOk());
    }

    @Test
    void anonymousMeIsNotAnError() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/api/auth/me")).andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false))
                .andExpect(jsonPath("$.user").doesNotExist());
    }

    @Test
    void devQuickLoginIsNotExposedOutsideDevProfile() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/api/auth/dev/accounts")).andExpect(status().isNotFound());
        mvc.perform(MockMvcRequestBuilders.post("/api/auth/dev/login").contentType("application/json").content("{\"osuUserId\":1001}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void configuredSuperAdminGetsGlobalPermissions() throws Exception {
        String admin = login(SUPER_ADMIN);
        get("/api/auth/me", admin).andExpect(jsonPath("$.superAdmin").value(true));
        String host = login(41L);
        long id = createTournament(host, null);
        JsonNode detail = body(get("/api/tournaments/" + id, admin).andExpect(status().isOk()));
        assertThat(detail.get("myRoles").toString()).contains("SUPER_ADMIN");
        assertThat(detail.get("myPermissions").toString()).contains("manage").contains("staff").contains("match");
    }

    @Test
    void adminIdsAcceptLegacyStaffVariableAndIgnoreGarbage() {
        TourneyProperties props = new TourneyProperties();
        props.setAdminOsuIds("1, 2 ,abc,-5");
        props.setLegacyStaffOsuIds("3");
        assertThat(props.adminIds()).containsExactlyInAnyOrder(1L, 2L, 3L);
        assertThat(props.isSuperAdmin(3L)).isTrue();
        assertThat(props.isSuperAdmin(4L)).isFalse();
    }
}
