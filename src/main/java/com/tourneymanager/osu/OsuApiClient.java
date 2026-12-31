package com.tourneymanager.osu;

import com.fasterxml.jackson.core.JsonProcessingException;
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
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.TreeMap;
import java.util.Map;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import org.springframework.beans.factory.annotation.Autowired;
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
    private static final int MAX_MATCH_PAGES = 100;
    private static final Logger log = LoggerFactory.getLogger(OsuApiClient.class);

    private final OsuProperties props;
    private final ObjectMapper json;
    private final RestClient rest;
    private final Cache<String, String> cache;
    private final RequestThrottle throttle;

    private String cachedToken;
    private Instant tokenExpiresAt = Instant.EPOCH;

    @Autowired
    public OsuApiClient(OsuProperties props, ObjectMapper json) {
        this(props, json, Ticker.systemTicker(), 16L * 1024 * 1024);
    }

    OsuApiClient(OsuProperties props, ObjectMapper json, Ticker ticker, long maxWeight) {
        Duration ttl = props.getCacheTtl();
        this.cache = Caffeine.newBuilder().ticker(ticker)
                .expireAfterWrite(ttl == null || ttl.isNegative() ? Duration.ZERO : ttl)
                .maximumWeight(maxWeight)
                .weigher((String key, String body) -> 128 + 2 * (key.length() + body.length()))
                .recordStats().build();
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
            String status = root.path("status").asText(set.path("status").asText(""));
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
                    cover,
                    status);
        } catch (OsuApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new OsuApiException(OsuApiException.Kind.BAD_RESPONSE, 200, "Unable to parse beatmap: " + ex.getMessage());
        }
    }

    public MatchInfo getMatch(long matchId) {
        // Live lobbies change between imports. Do not cache their event history as beatmap metadata.
        String url = props.getApiBaseUrl() + "/matches/" + matchId;
        try {
            JsonNode root = json.readTree(getPublic(url));
            JsonNode match = root.path("match");
            if (match.path("id").asLong(root.path("id").asLong(matchId)) != matchId) {
                throw invalidMatch("Unexpected match id");
            }
            Iterable<JsonNode> games;
            if (root.has("events")) {
                games = eventGames(url, root);
            } else {
                JsonNode legacy = root.path("games").isArray() ? root.path("games") : match.path("games");
                if (!legacy.isArray()) {
                    throw invalidMatch("Missing match events or games");
                }
                games = legacy;
            }
            Map<Long, GameInfo> completed = new LinkedHashMap<>();
            boolean unfinished = false;
            for (JsonNode game : games) {
                if (game.path("end_time").isNull()
                        || game.path("id").asLong() == root.path("current_game_id").asLong(-1)) {
                    unfinished = true;
                    continue;
                }
                GameInfo parsed = parseGame(game);
                completed.put(parsed.id(), parsed);
            }
            if (unfinished && completed.isEmpty()) {
                throw new OsuApiException(OsuApiException.Kind.GAME_IN_PROGRESS, 200, "No finished games yet");
            }
            return new MatchInfo(matchId, List.copyOf(completed.values()));
        } catch (JsonProcessingException ex) {
            throw invalidMatch("Unable to parse match");
        }
    }

    // The default page can be the newest one. Pin the initial bounds so a live
    // lobby cannot keep extending the import, and replay in event order.
    private Iterable<JsonNode> eventGames(String url, JsonNode root) throws JsonProcessingException {
        long first = root.path("first_event_id").asLong();
        long latest = root.path("latest_event_id").asLong();
        TreeMap<Long, JsonNode> events = new TreeMap<>();
        JsonNode page = root;
        for (int pageNumber = 1; ; pageNumber++) {
            if (!page.path("events").isArray()) {
                throw invalidMatch("Missing match events");
            }
            int previousSize = events.size();
            for (JsonNode event : page.path("events")) {
                long id = event.path("id").asLong();
                if (id <= 0) {
                    throw invalidMatch("Missing event id");
                }
                if (latest == 0 || id <= latest) {
                    events.putIfAbsent(id, event.path("game"));
                }
            }
            if (events.isEmpty() && first == 0 && latest == 0) {
                return List.of();
            }
            if (events.size() == previousSize) {
                throw invalidMatch("Incomplete match event history");
            }
            String cursor;
            if (first > 0 && events.firstKey() > first) {
                cursor = "before=" + events.firstKey();
            } else if (events.lastKey() < latest) {
                cursor = "after=" + events.lastKey();
            } else {
                return events.values().stream().filter(game -> !game.isMissingNode() && !game.isNull()).toList();
            }
            if (pageNumber >= MAX_MATCH_PAGES) {
                throw invalidMatch("Too many match event pages");
            }
            page = json.readTree(getPublic(url + "?" + cursor));
        }
    }

    private static GameInfo parseGame(JsonNode game) {
        long gameId = game.path("id").asLong();
        long beatmapId = game.path("beatmap_id").asLong(game.path("beatmap").path("id").asLong());
        if (gameId <= 0 || beatmapId <= 0 || !game.path("scores").isArray()) {
            throw invalidMatch("Incomplete match game");
        }
        List<ScoreInfo> scores = new ArrayList<>();
        for (JsonNode score : game.path("scores")) {
            long userId = score.path("user_id").asLong();
            if (userId <= 0 || !score.hasNonNull("score")) {
                throw invalidMatch("Incomplete match score");
            }
            Double accuracy = score.hasNonNull("accuracy") ? score.get("accuracy").asDouble() * 100.0 : null;
            Integer maxCombo = score.hasNonNull("max_combo") ? score.get("max_combo").asInt() : null;
            boolean pass = score.path("pass").asBoolean(score.path("match").path("pass").asBoolean(true));
            scores.add(new ScoreInfo(userId, score.path("score").asLong(), accuracy, maxCombo, pass,
                    normalizeMods(score.path("mods"))));
        }
        String title = game.path("beatmap").path("title").asText("");
        Instant startTime = parseInstant(game.get("start_time"));
        Instant endTime = parseInstant(game.get("end_time"));
        return new GameInfo(gameId, beatmapId, title, normalizeMods(game.path("mods")), List.copyOf(scores),
                startTime, endTime);
    }

    private static Instant parseInstant(JsonNode node) {
        if (node == null || node.isNull() || !node.isTextual()) {
            return null;
        }
        String text = node.asText().trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException ignored) {
            try {
                return Instant.parse(text);
            } catch (DateTimeParseException ignoredAgain) {
                return null;
            }
        }
    }

    private static OsuApiException invalidMatch(String message) {
        return new OsuApiException(OsuApiException.Kind.BAD_RESPONSE, 200, message);
    }

    public void clearCaches() {
        cache.invalidateAll();
        cache.cleanUp();
    }

    public record MetadataCacheStats(long entries, long weight, double hitRate, long evictions) {}

    public MetadataCacheStats metadataCacheStats() {
        cache.cleanUp();
        var stats = cache.stats();
        return new MetadataCacheStats(cache.estimatedSize(),
                cache.policy().eviction().orElseThrow().weightedSize().orElseThrow(),
                stats.hitRate(), stats.evictionCount());
    }

    private String getPublic(String url) {
        return getRaw(url, null, true, url);
    }

    private String cached(String key, Supplier<String> loader) {
        Duration ttl = props.getCacheTtl();
        return ttl == null || ttl.isZero() || ttl.isNegative() ? loader.get() : cache.get(key, k -> loader.get());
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
