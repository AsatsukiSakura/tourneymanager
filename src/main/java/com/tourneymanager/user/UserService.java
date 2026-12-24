package com.tourneymanager.user;

import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.common.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UserService {
    private final UserMapper mapper;

    public Optional<User> findByOsuUserId(long osuUserId) {
        return mapper.findByOsuUserId(osuUserId);
    }

    public User requireByOsuUserId(long osuUserId) {
        return mapper.findByOsuUserId(osuUserId)
                .orElseThrow(() -> ApiException.notFound("用户不存在"));
    }

    public User requireById(long id) {
        return mapper.findById(id).orElseThrow(() -> ApiException.notFound("用户不存在"));
    }

    public Optional<User> findById(long id) {
        return mapper.findById(id);
    }

    @Transactional
    public User ensureUser(long osuUserId, String username) {
        String cleanName = cleanUsername(username, osuUserId);
        Optional<User> existing = mapper.findByOsuUserId(osuUserId);
        if (existing.isPresent()) {
            User user = existing.get();
            // Only replace the auto-generated placeholder; never overwrite a real stored username.
            String placeholder = cleanUsername(null, osuUserId);
            if (username != null && !username.isBlank() && placeholder.equals(user.getUsername())
                    && !cleanName.equals(user.getUsername())) {
                mapper.updateUsername(user.getId(), cleanName);
                user.setUsername(cleanName);
            }
            return user;
        }
        User user = new User();
        user.setOsuUserId(osuUserId);
        user.setUsername(cleanName);
        mapper.insert(user);
        return mapper.findByOsuUserId(osuUserId).orElseThrow();
    }

    @Transactional
    public User syncOsuProfile(OsuProfile profile) {
        Optional<User> existing = mapper.findByOsuUserId(profile.osuUserId());
        User user = existing.orElseGet(() -> {
            User created = new User();
            created.setOsuUserId(profile.osuUserId());
            created.setUsername(cleanUsername(profile.username(), profile.osuUserId()));
            created.setAvatarUrl(profile.avatarUrl());
            created.setCountryCode(profile.countryCode());
            created.setPp(profile.pp());
            created.setGlobalRank(profile.globalRank());
            mapper.insert(created);
            return created;
        });
        if (existing.isPresent()) {
            user.setUsername(cleanUsername(profile.username(), profile.osuUserId()));
            user.setAvatarUrl(profile.avatarUrl());
            user.setCountryCode(profile.countryCode());
            user.setPp(profile.pp());
            user.setGlobalRank(profile.globalRank());
            mapper.updateProfile(user);
        }
        return mapper.findByOsuUserId(profile.osuUserId()).orElseThrow();
    }

    public AuthUser toAuthUser(User user) {
        return AuthUser.from(user);
    }

    public static String cleanUsername(String username, long osuUserId) {
        String value = username == null ? "" : username.replaceAll("(?U)^\\s+|\\s+$", "");
        if (value.isEmpty()) {
            value = "Player " + osuUserId;
        }
        return value.length() > 64 ? value.substring(0, 64) : value;
    }

    public record OsuProfile(long osuUserId, String username, String avatarUrl, String countryCode,
                             BigDecimal pp, Integer globalRank) {
    }
}
