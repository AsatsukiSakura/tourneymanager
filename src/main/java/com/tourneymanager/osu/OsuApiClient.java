package com.tourneymanager.osu;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tourneymanager.osu.OsuModels.BeatmapInfo;
import com.tourneymanager.osu.OsuModels.GameInfo;
import com.tourneymanager.osu.OsuModels.MatchInfo;
import com.tourneymanager.osu.OsuModels.ScoreInfo;
import com.tourneymanager.user.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Isolated osu! API v2 client.
 *
 * <p>End-user OAuth tokens are never cached here; they are only used for /me/osu.
 * Server-to-server calls use a cached client_credentials token, a short-lived metadata cache,
 * a sliding-window rate limit, request timeouts and bounded retries for 429/5xx responses.</p>
 */
@Component
public class OsuApiClient {
    private static final Logger log = LoggerFactory.getLogger(OsuApiClient.class);

    private final OsuProperties props;
    private final ObjectMapper json;
    private final RestClient rest;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final RequestThrottle throttle;

    private String cachedToken;
    private Instant tokenExpiresAt = Instant.EPOCH;

    public OsuApiClient(OsuProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        int timeoutMs = (int) Math.max(100, props.getTimeout().toMillis());
        factory.setConnectTimeout(timeoutMs);
        factory.setReadTimeout(timeoutMs);
        this.rest = RestClient.builder().requestFactory(factory).build();
        this.throttle = new RequestThrottle(props.getMinIntervalMs(), props.getMaxRequestsPerMinute());
    }

    public boolean configured() {
        return props.configured();
    }

    public String buildAuthorizeUrl(String state) {
        if (!props.configured()) {
            throw new OsuApiException(OsuApiException.Kind.NOT_CONFIGURED, 0, "osu! OAuth is not configured");
        }
        return props.getAuthorizeUrl()
                + "?client_id=" + encode(props.getClientId())
                + "&redirect_uri=" + encode(props.getRedirectUri())
                + "&response_type=code&scope=identify&state=" + encode(state);
    }

    /** Exchanges an OAuth authorization code for a user access token. */
    public String exchangeCode(String code) {
        if (!props.configured()) {
            throw new OsuApiException(OsuApiException.Kind.NOT_CONFIGURED, 0, "osu! OAuth is not configured");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", props.getClientId());
        form.add("client_secret", props.getClientSecret());
        form.add("code", code);
        form.add("grant_type", "authorization_code");
        form.add("redirect_uri", props.getRedirectUri());
        JsonNode root = postToken(form);
        String token = root.path("access_token").asText(null);
        if (token == null || token.isBlank()) {
            throw new OsuApiException(OsuApiException.Kind.BAD_RESPONSE, 200, "OAuth token response missing access_token");
        }
        return token;
    }

    /** Calls /api/v2/me/osu with the user's OAuth access token. */
    public UserService.OsuProfile fetchMe(String userAccessToken) {
        String body = getRaw(props.getApiBaseUrl() + "/me/osu", userAccessToken, false, "me");
        try {
            JsonNode root = json.readTree(body);
            long id = root.path("id").asLong();
            if (id <= 0) {
                throw new OsuApiException(OsuApiException.Kind.BAD_RESPONSE, 200, "osu! user response missing id");
            }
            JsonNode stats = root.path("statistics");
            BigDecimal pp = stats.hasNonNull("pp") ? stats.get("pp").decimalValue() : null;
            Integer rank = stats.hasNonNull("global_rank") ? stats.get("global_rank").asInt() : null;
            return new UserService.OsuProfile(
                    id,
                    root.path("username").asText("Player " + id),
                    root.path("avatar_url").asText(null),
                    root.path("country_code").asText(null),
                    pp,
                    rank);
        } catch (OsuApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new OsuApiException(OsuApiException.Kind.BAD_RESPONSE, 200, "Unable to parse osu! profile: " + ex.getMessage());
        }
    }

    public BeatmapInfo getBeatmap(long beatmapId) {
        String body = cached("beatmap:" + beatmapId, () -> getPublic(props.getApiBaseUrl() + "/beatmaps/" + beatmapId));
        try {
            JsonNode root = json.readTree(body);
            JsonNode set = root.path("beatmapset");
            String artist = firstText(root, "artist", set.path("artist"));
            String title = firstText(root, "title", set.path("title"));
            String mapper = firstText(root, "creator", set.path("creator"));
            String cover = set.path("covers").path("cover").asText(root.path("cover_url").asText(null));
            BigDecimal rating = root.hasNonNull("difficulty_rating")
                    ? root.get("difficulty_rating").decimalValue().setScale(2, RoundingMode.HALF_UP) : null;
            Integer totalLength = root.hasNonNull("total_length") ? root.get("total_length").asInt() : null;
            BigDecimal bpm = root.hasNonNull("bpm") ? root.get("bpm").decimalValue().setScale(2, RoundingMode.HALF_UP) : null;
            return new BeatmapInfo(
                    root.path("id").asLong(beatmapId),
                    root.path("beatmapset_id").asLong(set.path("id").asLong(0)),
                    artist == null ? "" : artist,
                    title == null ? "" : title,
                    root.path("version").asText(""),
                    mapper == null ? "" : mapper,
                    rating,
                    root.path("mode").asText(null),
                    totalLength,
                    bpm,
                    cover);
        } catch (OsuApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new OsuApiException(OsuApiException.Kind.BAD_RESPONSE, 200, "Unable to parse beatmap: " + ex.getMessage());
        }
    }

    public MatchInfo getMatch(long matchId) {
        String body = cached("match:" + matchId, () -> getPublic(props.getApiBaseUrl() + "/matches/" + matchId));
        try {
            JsonNode root = json.readTree(body);
            JsonNode matchNode = root.path("match");
            JsonNode gamesNode = root.path("games").isArray() ? root.path("games") : matchNode.path("games");
            List<GameInfo> games = new ArrayList<>();
            int index = 0;
            for (JsonNode game : gamesNode) {
                index++;
                long gameId = game.path("id").asLong(index);
                long beatmapId = game.path("beatmap_id").asLong(game.path("beatmap").path("id").asLong(0));
                String beatmapTitle = game.path("beatmap").path("title").asText("");
                String mods = normalizeMods(game.path("mods"));
                List<ScoreInfo> scores = new ArrayList<>();
                for (JsonNode score : game.path("scores")) {
                    long userId = score.path("user_id").asLong(0);
                    if (userId <= 0) {
                        continue;
                    }
                    Double accuracy = score.hasNonNull("accuracy") ? score.get("accuracy").asDouble() * 100.0 : null;
                    Integer maxCombo = score.hasNonNull("max_combo") ? score.get("max_combo").asInt() : null;
                    boolean pass = !score.has("pass") || score.path("pass").asBoolean(true);
                    scores.add(new ScoreInfo(userId, score.path("score").asLong(0), accuracy, maxCombo, pass,
                            normalizeMods(score.path("mods"))));
                }
                games.add(new GameInfo(gameId, beatmapId, beatmapTitle, mods, scores));
            }
            long id = matchNode.path("id").asLong(root.path("id").asLong(matchId));
            return new MatchInfo(id > 0 ? id : matchId, games);
        } catch (OsuApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new OsuApiException(OsuApiException.Kind.BAD_RESPONSE, 200, "Unable to parse match: " + ex.getMessage());
        }
    }

    public void clearCaches() {
        cache.clear();
    }

    private String getPublic(String url) {
        return getRaw(url, null, true, url);
    }

    private <T> T cached(String key, Supplier<T> loader) {
        Duration ttl = props.getCacheTtl();
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            return loader.get();
        }
        Instant now = Instant.now();
        CacheEntry entry = cache.get(key);
        if (entry != null && entry.expiresAt().isAfter(now)) {
            @SuppressWarnings("unchecked")
            T value = (T) entry.value();
            return value;
        }
        T value = loader.get();
        cache.put(key, new CacheEntry(value, now.plus(ttl)));
        return value;
    }

    private String getRaw(String url, String bearer, boolean clientToken, String label) {
        int maxAttempts = Math.max(1, props.getMaxRetries() + 1);
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            throttle.acquire();
            try {
                String token = bearer != null ? bearer : (clientToken ? accessToken() : null);
                RestClient.RequestHeadersSpec<?> request = rest.get().uri(url)
                        .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
                if (token != null) {
                    request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
                }
                ResponseEntity<String> response = request.retrieve().toEntity(String.class);
                return response.getBody() == null ? "{}" : response.getBody();
            } catch (RestClientResponseException ex) {
                int status = ex.getStatusCode().value();
                if (status == 401 && clientToken) {
                    invalidateToken();
                    if (attempt < maxAttempts) {
                        continue;
                    }
                }
                if (status == 429 && attempt < maxAttempts) {
                    sleep(retryAfterMillis(ex));
                    continue;
                }
                if (status >= 500 && attempt < maxAttempts) {
                    sleep(Math.min(1000L, 150L * attempt));
                    continue;
                }
                if (status == 429) {
                    throw new OsuApiException(OsuApiException.Kind.RATE_LIMITED, 429, "osu! API rate limited: " + label);
                }
                throw new OsuApiException(OsuApiException.Kind.UPSTREAM_ERROR, status, "osu! API error " + status + " for " + label);
            } catch (ResourceAccessException ex) {
                if (attempt < maxAttempts) {
                    sleep(150L * attempt);
                    continue;
                }
                throw new OsuApiException(OsuApiException.Kind.NETWORK_ERROR, 0, "osu! API network error: " + ex.getMessage());
            }
        }
        throw new OsuApiException(OsuApiException.Kind.UPSTREAM_ERROR, 0, "osu! API request failed");
    }

    private String accessToken() {
        if (!props.configured()) {
            throw new OsuApiException(OsuApiException.Kind.NOT_CONFIGURED, 0, "osu! API client credentials are not configured");
        }
        synchronized (this) {
            Instant now = Instant.now();
            if (cachedToken != null && tokenExpiresAt.isAfter(now)) {
                return cachedToken;
            }
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("client_id", props.getClientId());
            form.add("client_secret", props.getClientSecret());
            form.add("grant_type", "client_credentials");
            form.add("scope", "public");
            JsonNode root = postToken(form);
            String token = root.path("access_token").asText(null);
            if (token == null || token.isBlank()) {
                throw new OsuApiException(OsuApiException.Kind.BAD_RESPONSE, 200, "Client token response missing access_token");
            }
            long expiresIn = root.path("expires_in").asLong(3600);
            // Refresh ahead of expiry: 10% of the lifetime, at least 1s and at most 60s.
            long margin = Math.min(60L, Math.max(1L, expiresIn / 10));
            cachedToken = token;
            tokenExpiresAt = now.plusSeconds(Math.max(0L, expiresIn - margin));
            return cachedToken;
        }
    }

    private synchronized void invalidateToken() {
        cachedToken = null;
        tokenExpiresAt = Instant.EPOCH;
    }

    private JsonNode postToken(MultiValueMap<String, String> form) {
        int maxAttempts = Math.max(1, props.getMaxRetries() + 1);
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            throttle.acquire();
            try {
                ResponseEntity<String> response = rest.post().uri(props.getTokenUrl())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .accept(MediaType.APPLICATION_JSON)
                        .body(form)
                        .retrieve()
                        .toEntity(String.class);
                String body = response.getBody();
                return json.readTree(body == null ? "{}" : body);
            } catch (RestClientResponseException ex) {
                int status = ex.getStatusCode().value();
                if ((status == 429 || status >= 500) && attempt < maxAttempts) {
                    sleep(status == 429 ? retryAfterMillis(ex) : Math.min(1000L, 150L * attempt));
                    continue;
                }
                if (status == 429) {
                    throw new OsuApiException(OsuApiException.Kind.RATE_LIMITED, 429, "osu! OAuth token endpoint rate limited");
                }
                throw new OsuApiException(OsuApiException.Kind.UPSTREAM_ERROR, status, "osu! OAuth token request failed");
            } catch (ResourceAccessException ex) {
                if (attempt < maxAttempts) {
                    sleep(150L * attempt);
                    continue;
                }
                throw new OsuApiException(OsuApiException.Kind.NETWORK_ERROR, 0, "osu! OAuth token network error");
            } catch (Exception ex) {
                throw new OsuApiException(OsuApiException.Kind.BAD_RESPONSE, 200, "Unable to parse token response");
            }
        }
        throw new OsuApiException(OsuApiException.Kind.UPSTREAM_ERROR, 0, "osu! OAuth token request failed");
    }

    private long retryAfterMillis(RestClientResponseException ex) {
        String header = ex.getResponseHeaders() == null ? null : ex.getResponseHeaders().getFirst("Retry-After");
        long millis = 500L;
        if (header != null) {
            try {
                millis = Long.parseLong(header.trim()) * 1000L;
            } catch (NumberFormatException ignored) {
                // Keep default delay for HTTP-date or malformed values.
            }
        }
        return Math.max(0L, Math.min(2000L, millis));
    }

    private static void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new OsuApiException(OsuApiException.Kind.NETWORK_ERROR, 0, "osu! API request interrupted");
        }
    }

    private static String firstText(JsonNode root, String field, JsonNode fallback) {
        if (root.hasNonNull(field) && !root.get(field).asText().isBlank()) {
            return root.get(field).asText();
        }
        if (fallback != null && fallback.isTextual() && !fallback.asText().isBlank()) {
            return fallback.asText();
        }
        return null;
    }

    private static String normalizeMods(JsonNode modsNode) {
        if (modsNode == null || modsNode.isMissingNode() || modsNode.isNull()) {
            return "NM";
        }
        if (modsNode.isArray()) {
            List<String> mods = new ArrayList<>();
            for (JsonNode mod : modsNode) {
                String value = mod.isObject() ? mod.path("acronym").asText("") : mod.asText("");
                if (value != null && !value.isBlank()) {
                    mods.add(value);
                }
            }
            return mods.isEmpty() ? "NM" : mods.stream().collect(Collectors.joining(","));
        }
        String text = modsNode.asText("NM");
        return text.isBlank() ? "NM" : text;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private record CacheEntry(Object value, Instant expiresAt) {
    }

    /** Simple outbound rate limiter: minimum spacing plus a sliding one-minute window. */
    private static final class RequestThrottle {
        private final long minIntervalMs;
        private final int maxPerMinute;
        private long lastRequestAt;
        private final Deque<Long> window = new ArrayDeque<>();

        private RequestThrottle(long minIntervalMs, int maxPerMinute) {
            this.minIntervalMs = Math.max(0, minIntervalMs);
            this.maxPerMinute = Math.max(1, maxPerMinute);
        }

        synchronized void acquire() {
            long now = System.currentTimeMillis();
            long wait = 0;
            if (minIntervalMs > 0 && lastRequestAt > 0) {
                wait = Math.max(wait, lastRequestAt + minIntervalMs - now);
            }
            while (!window.isEmpty() && now - window.peekFirst() >= 60_000L) {
                window.pollFirst();
            }
            if (window.size() >= maxPerMinute) {
                wait = Math.max(wait, window.peekFirst() + 60_000L - now);
            }
            if (wait > 0) {
                sleep(wait);
                now = System.currentTimeMillis();
            }
            lastRequestAt = now;
            window.addLast(now);
        }
    }
}
