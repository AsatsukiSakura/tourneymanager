package com.tourneymanager;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tourneymanager.osu.OsuApiClient;
import com.tourneymanager.osu.OsuApiException;
import com.tourneymanager.osu.OsuModels;
import com.tourneymanager.osu.OsuProperties;
import com.tourneymanager.support.OsuStubServer;
import com.tourneymanager.support.OsuStubServer.StubResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** osu! API v2 client against a local stub: parsing, token caching, rate limits and failures. */
class OsuApiClientTest {
    private static OsuStubServer stub;
    private static final String TOKEN = "{\"access_token\":\"client-token\",\"expires_in\":86400,\"token_type\":\"Bearer\"}";
    private static final String BEATMAP = """
            {"id":129891,"beatmapset_id":39804,"version":"FOUR DIMENSIONS","difficulty_rating":7.0123,
             "status":"ranked","mode":"osu","total_length":224,"bpm":200,
             "beatmapset":{"id":39804,"artist":"xi","title":"FREEDOM DiVE","creator":"Nakagawa-Kanon",
               "covers":{"cover":"https://assets.ppy.sh/beatmaps/39804/covers/cover.jpg"}}}
            """;

    @BeforeAll
    static void start() {
        stub = new OsuStubServer();
    }

    @AfterAll
    static void stop() {
        stub.close();
    }

    @BeforeEach
    void reset() {
        stub.reset();
        stub.setDefault("/oauth/token", StubResponse.json(200, TOKEN));
    }

    private OsuApiClient client(int maxRetries, Duration cacheTtl) {
        OsuProperties props = new OsuProperties();
        props.setClientId("123");
        props.setClientSecret("secret");
        props.setRedirectUri("http://127.0.0.1:8080/api/auth/osu/callback");
        props.setTokenUrl(stub.baseUrl() + "/oauth/token");
        props.setAuthorizeUrl(stub.baseUrl() + "/oauth/authorize");
        props.setApiBaseUrl(stub.baseUrl() + "/api/v2");
        props.setTimeout(Duration.ofSeconds(2));
        props.setCacheTtl(cacheTtl);
        props.setMinIntervalMs(0);
        props.setMaxRetries(maxRetries);
        props.setMaxRequestsPerMinute(1000);
        return new OsuApiClient(props, new ObjectMapper());
    }

    @Test
    void parsesBeatmapMetadataWithClientCredentialsToken() {
        stub.setDefault("/api/v2/beatmaps/129891", StubResponse.json(200, BEATMAP));
        OsuModels.BeatmapInfo info = client(0, Duration.ZERO).getBeatmap(129891);
        assertThat(info.artist()).isEqualTo("xi");
        assertThat(info.title()).isEqualTo("FREEDOM DiVE");
        assertThat(info.version()).isEqualTo("FOUR DIMENSIONS");
        assertThat(info.mapper()).isEqualTo("Nakagawa-Kanon");
        assertThat(info.beatmapsetId()).isEqualTo(39804);
        assertThat(info.starRating()).isEqualByComparingTo("7.01");
        assertThat(info.totalLength()).isEqualTo(224);
        assertThat(info.mode()).isEqualTo("osu");
        assertThat(info.status()).isEqualTo("ranked");
        // The client_credentials token is sent as a bearer token.
        assertThat(stub.requests()).anyMatch(r -> r.path().equals("/api/v2/beatmaps/129891")
                && "Bearer client-token".equals(r.authorization()));
        assertThat(stub.requests()).anyMatch(r -> r.path().equals("/oauth/token")
                && r.body().contains("grant_type=client_credentials") && r.body().contains("scope=public"));
    }

    @Test
    void cachesClientTokenAcrossRequests() {
        stub.setDefault("/api/v2/beatmaps/1", StubResponse.json(200, BEATMAP));
        stub.setDefault("/api/v2/beatmaps/2", StubResponse.json(200, BEATMAP));
        OsuApiClient client = client(0, Duration.ZERO);
        client.getBeatmap(1);
        client.getBeatmap(2);
        assertThat(stub.hits("/oauth/token")).isEqualTo(1);
    }

    @Test
    void refreshesTokenEarlyWhenItIsAboutToExpire() {
        stub.setDefault("/oauth/token", StubResponse.json(200, "{\"access_token\":\"short\",\"expires_in\":1}"));
        stub.setDefault("/api/v2/beatmaps/1", StubResponse.json(200, BEATMAP));
        OsuApiClient client = client(0, Duration.ZERO);
        client.getBeatmap(1);
        client.getBeatmap(1);
        // A 1s token is still nominally valid, but the 1s early-refresh margin forces a new token each call.
        assertThat(stub.hits("/oauth/token")).isEqualTo(2);
    }

    @Test
    void shortTermCacheAvoidsRepeatedUpstreamCalls() {
        stub.setDefault("/api/v2/beatmaps/7", StubResponse.json(200, BEATMAP));
        OsuApiClient client = client(0, Duration.ofMinutes(5));
        client.getBeatmap(7);
        client.getBeatmap(7);
        assertThat(stub.hits("/api/v2/beatmaps/7")).isEqualTo(1);
    }

    @Test
    void unauthorizedClientTokenIsReplacedBeforeRetry() {
        String path = "/api/v2/beatmaps/129891";
        stub.enqueue("/oauth/token", StubResponse.json(200, TOKEN));
        stub.setDefault("/oauth/token", StubResponse.json(200, "{\"access_token\":\"fresh-token\",\"expires_in\":86400}"));
        stub.enqueue(path, StubResponse.json(401, "{}"));
        stub.setDefault(path, StubResponse.json(200, BEATMAP));

        assertThat(client(1, Duration.ZERO).getBeatmap(129891).id()).isEqualTo(129891);
        assertThat(stub.hits("/oauth/token")).isEqualTo(2);
        assertThat(stub.requests()).filteredOn(r -> r.path().equals(path))
                .extracting(OsuStubServer.RecordedRequest::authorization)
                .containsExactly("Bearer client-token", "Bearer fresh-token");
    }

    @Test
    void retriesAfter429ThenSucceeds() {
        stub.enqueue("/api/v2/beatmaps/9", new StubResponse(429, "{}", Map.of("Retry-After", "0")));
        stub.setDefault("/api/v2/beatmaps/9", StubResponse.json(200, BEATMAP));
        OsuModels.BeatmapInfo info = client(2, Duration.ZERO).getBeatmap(9);
        assertThat(info.title()).isEqualTo("FREEDOM DiVE");
        assertThat(stub.hits("/api/v2/beatmaps/9")).isEqualTo(2);
    }

    @Test
    void persistent429SurfacesRateLimitError() {
        stub.setDefault("/api/v2/beatmaps/10", new StubResponse(429, "{}", Map.of("Retry-After", "0")));
        assertThatThrownBy(() -> client(1, Duration.ZERO).getBeatmap(10))
                .isInstanceOf(OsuApiException.class)
                .satisfies(ex -> {
                    OsuApiException e = (OsuApiException) ex;
                    assertThat(e.kind()).isEqualTo(OsuApiException.Kind.RATE_LIMITED);
                    assertThat(e.toApiException().status().value()).isEqualTo(502);
                    assertThat(e.toApiException().code()).isEqualTo("OSU_API_RATE_LIMITED");
                });
        assertThat(stub.hits("/api/v2/beatmaps/10")).isEqualTo(2);
    }

    @Test
    void upstreamErrorAndNotFoundAreMapped() {
        stub.setDefault("/api/v2/beatmaps/11", StubResponse.json(500, "{}"));
        stub.setDefault("/api/v2/beatmaps/12", StubResponse.json(404, "{}"));
        OsuApiClient client = client(1, Duration.ZERO);
        assertThatThrownBy(() -> client.getBeatmap(11)).isInstanceOf(OsuApiException.class)
                .extracting(ex -> ((OsuApiException) ex).upstreamStatus()).isEqualTo(500);
        assertThat(stub.hits("/api/v2/beatmaps/11")).isEqualTo(2); // one retry for 5xx
        assertThatThrownBy(() -> client.getBeatmap(12)).isInstanceOf(OsuApiException.class)
                .extracting(ex -> ((OsuApiException) ex).kind()).isEqualTo(OsuApiException.Kind.UPSTREAM_ERROR);
        assertThat(stub.hits("/api/v2/beatmaps/12")).isEqualTo(1); // 4xx is not retried
    }

    @Test
    void malformedJsonIsReportedAsBadResponse() {
        stub.setDefault("/api/v2/beatmaps/13", StubResponse.json(200, "<html>oops"));
        assertThatThrownBy(() -> client(0, Duration.ZERO).getBeatmap(13))
                .isInstanceOf(OsuApiException.class)
                .extracting(ex -> ((OsuApiException) ex).kind()).isEqualTo(OsuApiException.Kind.BAD_RESPONSE);
    }

    @Test
    void unreachableHostIsReportedAsNetworkError() {
        OsuProperties props = new OsuProperties();
        props.setClientId("1");
        props.setClientSecret("s");
        props.setTokenUrl("http://127.0.0.1:1/oauth/token");
        props.setApiBaseUrl("http://127.0.0.1:1/api/v2");
        props.setTimeout(Duration.ofMillis(500));
        props.setMinIntervalMs(0);
        props.setMaxRetries(0);
        OsuApiClient client = new OsuApiClient(props, new ObjectMapper());
        assertThatThrownBy(() -> client.getBeatmap(1)).isInstanceOf(OsuApiException.class)
                .extracting(ex -> ((OsuApiException) ex).kind()).isEqualTo(OsuApiException.Kind.NETWORK_ERROR);
    }

    @Test
    void unconfiguredClientFailsFastWithoutNetwork() {
        OsuApiClient client = new OsuApiClient(new OsuProperties(), new ObjectMapper());
        assertThat(client.configured()).isFalse();
        assertThatThrownBy(() -> client.getBeatmap(1)).isInstanceOf(OsuApiException.class)
                .extracting(ex -> ((OsuApiException) ex).kind()).isEqualTo(OsuApiException.Kind.NOT_CONFIGURED);
        assertThatThrownBy(() -> client.buildAuthorizeUrl("x")).isInstanceOf(OsuApiException.class);
    }

    @Test
    void parsesMultiplayerMatchGamesScoresAndMods() {
        stub.setDefault("/api/v2/matches/555", StubResponse.json(200, """
                {"match":{"id":555},
                 "games":[
                   {"id":1,"beatmap_id":100,"start_time":"2026-12-29T11:00:00Z","end_time":"2026-12-29T11:03:30Z","mods":["HD"],"beatmap":{"title":"Song"},
                    "scores":[{"user_id":10,"score":500000,"accuracy":0.9876,"max_combo":800,"pass":true,"mods":[]},
                              {"user_id":20,"score":400000,"accuracy":0.95,"max_combo":700,"pass":false,"mods":[]}]},
                   {"id":2,"beatmap_id":200,"mods":[{"acronym":"DT"},{"acronym":"HR"}],"scores":[]}]}
                """));
        OsuModels.MatchInfo match = client(0, Duration.ZERO).getMatch(555);
        assertThat(match.id()).isEqualTo(555);
        assertThat(match.games()).hasSize(2);
        OsuModels.GameInfo first = match.games().get(0);
        assertThat(first.beatmapId()).isEqualTo(100);
        assertThat(first.mods()).isEqualTo("HD");
        assertThat(first.startTime()).isEqualTo(java.time.Instant.parse("2026-12-29T11:00:00Z"));
        assertThat(first.endTime()).isEqualTo(java.time.Instant.parse("2026-12-29T11:03:30Z"));
        assertThat(first.scores()).hasSize(2);
        assertThat(first.scores().get(0).accuracy()).isCloseTo(98.76, org.assertj.core.data.Offset.offset(0.001));
        assertThat(first.scores().get(1).pass()).isFalse();
        assertThat(match.games().get(1).mods()).isEqualTo("DT,HR");
    }

    @Test
    void readsMatchEventPagesInOrderAndIgnoresUnfinishedGames() {
        String path = "/api/v2/matches/88";
        stub.enqueue(path, StubResponse.json(200, """
                {"match":{"id":88},"first_event_id":1,"latest_event_id":9,"events":[
                  {"id":6,"game":{"id":22,"beatmap_id":102,"scores":[]}},
                  {"id":5,"game":{"id":21,"beatmap_id":101,"scores":[]}}]}
                """));
        stub.enqueue(path, StubResponse.json(200, """
                {"events":[{"id":1,"detail":{"type":"match-created"}},{"id":2,"game":null},
                  {"id":3,"game":{"id":20,"beatmap":{"id":100},"scores":[
                    {"user_id":42,"score":123,"match":{"pass":false}}]}},
                  {"id":4,"game":{"id":21,"beatmap_id":101,"scores":[]}}]}
                """));
        stub.enqueue(path, StubResponse.json(200, """
                {"events":[{"id":8,"game":{"id":23,"end_time":null}},{"id":9,"detail":{"type":"player-joined"}}]}
                """));
        var match = client(0, Duration.ZERO).getMatch(88);
        assertThat(match.games()).extracting(OsuModels.GameInfo::id).containsExactly(20L, 21L, 22L);
        assertThat(match.games().get(0).scores().get(0).pass()).isFalse();
        assertThat(stub.requests()).filteredOn(req -> req.path().equals(path))
                .extracting(OsuStubServer.RecordedRequest::query).containsExactly(null, "before=5", "after=6");
    }

    @Test
    void distinguishesEmptyMatchFromMalformedOrStalledHistory() {
        String path = "/api/v2/matches/89";
        var api = client(0, Duration.ZERO);
        stub.enqueue(path, StubResponse.json(200, "{\"events\":[]}"));
        stub.enqueue(path, StubResponse.json(200, "{\"events\":[{\"id\":1,\"game\":{\"id\":2,\"end_time\":null}}]}"));
        stub.enqueue(path, StubResponse.json(200, "{\"match\":{}}"));
        stub.setDefault(path, StubResponse.json(200, "{\"first_event_id\":1,\"events\":[{\"id\":2}]}"));
        assertThat(api.getMatch(89).games()).isEmpty();
        assertThatThrownBy(() -> api.getMatch(89)).isInstanceOf(OsuApiException.class)
                .extracting(ex -> ((OsuApiException) ex).kind()).isEqualTo(OsuApiException.Kind.GAME_IN_PROGRESS);
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> api.getMatch(89)).isInstanceOf(OsuApiException.class)
                    .extracting(ex -> ((OsuApiException) ex).kind()).isEqualTo(OsuApiException.Kind.BAD_RESPONSE);
        }
    }

    @Test
    void authorizeUrlUsesIdentifyScopeAndEncodesState() {
        String url = client(0, Duration.ZERO).buildAuthorizeUrl("a b+c");
        assertThat(url).startsWith(stub.baseUrl() + "/oauth/authorize?client_id=123")
                .contains("response_type=code")
                .contains("scope=identify")
                .contains("state=a+b%2Bc")
                .contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A8080%2Fapi%2Fauth%2Fosu%2Fcallback");
    }
}
