package com.tourneymanager.auth;

import com.tourneymanager.user.User;

import java.math.BigDecimal;

public record AuthUser(long id, long osuUserId, String username, String avatarUrl, String countryCode,
                       BigDecimal pp, Integer globalRank) {
    public static AuthUser from(User user) {
        return new AuthUser(user.getId(), user.getOsuUserId(), user.getUsername(), user.getAvatarUrl(),
                user.getCountryCode(), user.getPp(), user.getGlobalRank());
    }
}
