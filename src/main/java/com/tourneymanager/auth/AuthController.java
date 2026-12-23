package com.tourneymanager.auth;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.tourneymanager.osu.OsuApiClient;
import com.tourneymanager.tournament.StaffRole;
import com.tourneymanager.tournament.TournamentStaffRole;
import com.tourneymanager.tournament.TournamentStaffRoleMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final TournamentAuthService authService;
    private final TournamentStaffRoleMapper staffRoleMapper;
    private final OsuApiClient osuApiClient;
    private final Environment environment;
    private final AuthCookieService cookieService;

    @GetMapping("/me")
    public AuthMe me() {
        boolean dev = environment.acceptsProfiles(Profiles.of("dev"));
        boolean osuConfigured = osuApiClient.configured();
        return authService.currentUser()
                .map(user -> new AuthMe(true, user, authService.isSuperAdmin(user),
                        staffRoleMapper.findByOsuUserId(user.osuUserId()).stream()
                                .map(r -> new StaffAssignment(r.getTournamentId(), r.getRoleName()))
                                .toList(),
                        dev, osuConfigured))
                .orElseGet(() -> new AuthMe(false, null, false, List.of(), dev, osuConfigured));
    }

    @PostMapping("/logout")
    public Map<String, String> logout(HttpServletResponse response) {
        if (StpUtil.isLogin()) {
            try {
                StpUtil.logout();
            } catch (Exception ignored) {
                // Logout is idempotent.
            }
        }
        cookieService.clearSessionCookie(response);
        return Map.of("message", "已退出登录");
    }

    public record StaffAssignment(long tournamentId, StaffRole role) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AuthMe(boolean authenticated, AuthUser user, boolean superAdmin,
                         List<StaffAssignment> staffRoles, boolean devAuthEnabled, boolean osuLoginConfigured) {
    }
}
