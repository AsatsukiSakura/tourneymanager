package com.tourneymanager.auth;

import cn.dev33.satoken.stp.StpInterface;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class StpInterfaceImpl implements StpInterface {
    private final TournamentAuthService authService;

    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        return authService.stpPermissions(parseLoginId(loginId));
    }

    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        return authService.stpRoles(parseLoginId(loginId));
    }

    private long parseLoginId(Object loginId) {
        if (loginId instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(loginId));
        } catch (NumberFormatException ex) {
            return -1L;
        }
    }
}
