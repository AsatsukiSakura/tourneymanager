package com.tourneymanager.osu;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Data
@ConfigurationProperties(prefix = "tourney.osu")
public class OsuProperties {
    private String clientId = "";
    private String clientSecret = "";
    private String redirectUri = "http://127.0.0.1:8080/api/auth/osu/callback";
    private String authorizeUrl = "https://osu.ppy.sh/oauth/authorize";
    private String tokenUrl = "https://osu.ppy.sh/oauth/token";
    private String apiBaseUrl = "https://osu.ppy.sh/api/v2";
    private Duration timeout = Duration.ofSeconds(5);
    private Duration cacheTtl = Duration.ofMinutes(5);
    private long minIntervalMs = 100;
    private int maxRetries = 2;
    private int maxRequestsPerMinute = 60;

    public boolean configured() {
        return clientId != null && !clientId.isBlank()
                && clientSecret != null && !clientSecret.isBlank()
                && redirectUri != null && !redirectUri.isBlank();
    }
}
