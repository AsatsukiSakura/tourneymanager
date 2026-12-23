package com.tourneymanager.dev;

import cn.dev33.satoken.stp.StpUtil;
import com.tourneymanager.auth.AuthCookieService;
import com.tourneymanager.auth.AuthUser;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.tournament.StaffRole;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentMapper;
import com.tourneymanager.tournament.TournamentStatus;
import com.tourneymanager.user.User;
import com.tourneymanager.user.UserService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Profile("dev")
@RestController
@RequestMapping("/api/auth/dev")
@RequiredArgsConstructor
public class DevAuthController {
    private final UserService userService;
    private final TournamentMapper tournamentMapper;
    private final AuthCookieService cookieService;

    @GetMapping("/accounts")
    public List<DevAccountView> accounts() {
        // findMine expects the internal user id, so resolve the demo host's osu! id first.
        Long demoTournamentId = userService.findByOsuUserId(DevAccountCatalog.DEMO_TOURNAMENT_CREATOR_ID)
                .map(host -> tournamentMapper.findMine(host.getId()).stream()
                        .filter(t -> t.getStatus() != TournamentStatus.ARCHIVED)
                        .min(java.util.Comparator.comparing(Tournament::getId))
                        .map(Tournament::getId)
                        .orElse(null))
                .orElse(null);
        return DevAccountCatalog.ACCOUNTS.stream()
                .map(a -> new DevAccountView(a.osuUserId(), a.username(), a.staffRole(), a.label(), demoTournamentId))
                .toList();
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DevLoginResponse login(@Valid @RequestBody DevLoginRequest request, HttpServletResponse response) {
        User user = userService.ensureUser(request.osuUserId(), request.username());
        StpUtil.login(user.getOsuUserId());
        cookieService.writeSessionCookie(response, StpUtil.getTokenValue());
        return new DevLoginResponse(true, AuthUser.from(user));
    }

    public record DevAccountView(long osuUserId, String username, StaffRole staffRole, String label, Long tournamentId) {
    }

    public record DevLoginRequest(
            @NotNull(message = "请选择演示账号") @Positive(message = "osu! 用户 ID 必须为正整数")
            @Max(value = 2147483647, message = "osu! 用户 ID 超出范围") Long osuUserId,
            @Size(max = 64, message = "用户名不能超过 64 个字符") String username) {
    }

    public record DevLoginResponse(boolean authenticated, AuthUser user) {
    }
}
