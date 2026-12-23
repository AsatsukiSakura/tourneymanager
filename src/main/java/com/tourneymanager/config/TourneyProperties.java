package com.tourneymanager.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashSet;
import java.util.Set;

@Data
@ConfigurationProperties(prefix = "tourney")
public class TourneyProperties {
    private String adminOsuIds = "";
    private String legacyStaffOsuIds = "";
    private String frontendBaseUrl = "http://127.0.0.1:5173";
    private Dev dev = new Dev();

    @Data
    public static class Dev {
        private boolean seedDemo = false;
    }

    public Set<Long> adminIds() {
        Set<Long> ids = new LinkedHashSet<>();
        collectIds(adminOsuIds, ids);
        collectIds(legacyStaffOsuIds, ids);
        return ids;
    }

    public boolean isSuperAdmin(long osuUserId) {
        return adminIds().contains(osuUserId);
    }

    private static void collectIds(String csv, Set<Long> target) {
        if (csv == null || csv.isBlank()) {
            return;
        }
        for (String part : csv.split(",")) {
            String value = part.trim();
            if (value.isEmpty()) {
                continue;
            }
            try {
                long id = Long.parseLong(value);
                if (id > 0) {
                    target.add(id);
                }
            } catch (NumberFormatException ignored) {
                // Ignore malformed environment entries instead of failing startup.
            }
        }
    }
}
