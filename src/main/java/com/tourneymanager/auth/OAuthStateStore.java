package com.tourneymanager.auth;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side one-time OAuth state store with a short TTL. Bound to an HttpOnly cookie in the controller.
 */
@Component
public class OAuthStateStore {
    private static final Duration TTL = Duration.ofMinutes(5);
    private final Map<String, Instant> states = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    public String issue() {
        prune();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        states.put(state, Instant.now().plus(TTL));
        return state;
    }

    /** Atomically validates and removes a state so it can never be replayed. */
    public boolean consume(String state) {
        if (state == null || state.isBlank()) {
            return false;
        }
        Instant expiry = states.remove(state);
        return expiry != null && expiry.isAfter(Instant.now());
    }

    public boolean isPending(String state) {
        if (state == null || state.isBlank()) {
            return false;
        }
        Instant expiry = states.get(state);
        return expiry != null && expiry.isAfter(Instant.now());
    }

    private void prune() {
        Instant now = Instant.now();
        states.entrySet().removeIf(e -> !e.getValue().isAfter(now));
    }
}
