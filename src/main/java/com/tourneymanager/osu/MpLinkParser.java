package com.tourneymanager.osu;

import com.tourneymanager.common.ApiException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses osu! multiplayer links: full community/matches URL, legacy mp URL or a bare numeric id. */
public final class MpLinkParser {
    private static final Pattern MATCH_URL = Pattern.compile(
            "^https?://osu\\.ppy\\.sh/(?:community/matches|mp)/(\\d{1,10})/?(?:[?#].*)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIGITS = Pattern.compile("^\\d{1,10}$");

    private MpLinkParser() {
    }

    public record MpLink(String link, Long matchId) {
        public boolean present() {
            return matchId != null;
        }
    }

    public static MpLink parse(String raw, boolean allowEmpty) {
        if (raw == null || raw.isBlank()) {
            if (allowEmpty) {
                return new MpLink(null, null);
            }
            throw ApiException.badRequest("INVALID_MP_LINK", "请输入 mp link 或房间 ID");
        }
        String value = raw.trim();
        String digits = null;
        if (DIGITS.matcher(value).matches()) {
            digits = value;
        } else {
            Matcher matcher = MATCH_URL.matcher(value);
            if (matcher.matches()) {
                digits = matcher.group(1);
            }
        }
        long id;
        try {
            id = digits == null ? -1 : Long.parseLong(digits);
        } catch (NumberFormatException ex) {
            id = -1;
        }
        if (id <= 0 || id > 2147483647L) {
            throw ApiException.badRequest("INVALID_MP_LINK",
                    "mp link 格式不正确，应为 https://osu.ppy.sh/community/matches/{id} 或纯数字 ID");
        }
        return new MpLink("https://osu.ppy.sh/community/matches/" + id, id);
    }
}
