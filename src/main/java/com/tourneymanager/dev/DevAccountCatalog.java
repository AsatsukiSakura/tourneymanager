package com.tourneymanager.dev;

import com.tourneymanager.tournament.StaffRole;

import java.util.List;

/** Fixed demo identities used by the explicit dev profile only. */
public final class DevAccountCatalog {
    private DevAccountCatalog() {
    }

    public record Account(long osuUserId, String username, StaffRole staffRole, String label) {
    }

    public static final long DEMO_TOURNAMENT_CREATOR_ID = 1001L;

    public static final List<Account> ACCOUNTS = List.of(
            new Account(1001L, "DemoHost", StaffRole.HOST, "赛事主办"),
            new Account(1002L, "DemoAdmin", StaffRole.ADMIN, "赛事管理员"),
            new Account(1003L, "DemoMappooler", StaffRole.MAPPOOLER, "图池负责人"),
            new Account(1004L, "DemoReferee", StaffRole.REFEREE, "裁判"),
            new Account(1005L, "DemoStreamer", StaffRole.STREAMER, "直播"),
            new Account(1006L, "DemoCommentator", StaffRole.COMMENTATOR, "解说"),
            new Account(2001L, "AoiSora", null, "选手 · AoiSora"),
            new Account(2002L, "KuroHane", null, "选手 · KuroHane"),
            new Account(2003L, "Mikan", null, "选手 · Mikan"),
            new Account(2004L, "Yuki", null, "选手 · Yuki"),
            new Account(2005L, "Rin", null, "选手 · Rin"),
            new Account(2006L, "Sora", null, "选手 · Sora"),
            new Account(2007L, "Kaito", null, "选手 · Kaito"),
            new Account(2008L, "Nagi", null, "选手 · Nagi"),
            new Account(3001L, "CoachRen", null, "教练 · CoachRen"),
            new Account(3002L, "CoachKira", null, "教练 · CoachKira"),
            new Account(3003L, "CoachSaki", null, "教练 · CoachSaki")
    );
}
