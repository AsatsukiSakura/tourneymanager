package com.tourneymanager.dev;

import com.tourneymanager.bracket.BracketMatch;
import com.tourneymanager.bracket.BracketMatchMapper;
import com.tourneymanager.bracket.BracketSection;
import com.tourneymanager.bracket.BracketService;
import com.tourneymanager.bracket.GameStatus;
import com.tourneymanager.bracket.MatchStatus;
import com.tourneymanager.coach.CoachRegistration;
import com.tourneymanager.coach.CoachRegistrationMapper;
import com.tourneymanager.config.TourneyProperties;
import com.tourneymanager.draft.DraftService;
import com.tourneymanager.draft.DraftSession;
import com.tourneymanager.draft.DraftSessionMapper;
import com.tourneymanager.battleroyale.*;
import com.tourneymanager.icpc.*;
import com.tourneymanager.osu.OsuApiClient;
import com.tourneymanager.osu.OsuModels;
import com.tourneymanager.prelim.*;
import com.tourneymanager.mappool.Mappool;
import com.tourneymanager.mappool.MappoolMapper;
import com.tourneymanager.mappool.MappoolSlot;
import com.tourneymanager.mappool.MappoolSlotMapper;
import com.tourneymanager.mappool.SlotCategory;
import com.tourneymanager.mappool.Stage;
import com.tourneymanager.mappool.StageMapper;
import com.tourneymanager.mappool.StageType;
import com.tourneymanager.qualifier.QualifierScore;
import com.tourneymanager.qualifier.QualifierScoreMapper;
import com.tourneymanager.qualifier.QualifierService;
import com.tourneymanager.qualifier.QualifierSession;
import com.tourneymanager.qualifier.QualifierSessionMapper;
import com.tourneymanager.qualifier.QualifierSessionStatus;
import com.tourneymanager.registration.BwsCalculator;
import com.tourneymanager.registration.Entrant;
import com.tourneymanager.registration.EntrantMapper;
import com.tourneymanager.registration.Registration;
import com.tourneymanager.registration.RegistrationMapper;
import com.tourneymanager.registration.RegistrationStatus;
import com.tourneymanager.team.*;
import com.tourneymanager.tournament.*;
import com.tourneymanager.user.User;
import com.tourneymanager.user.UserMapper;
import com.tourneymanager.user.UserService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Seeds a deterministic demo dataset when the explicit {@code dev} profile is active.
 * It is idempotent: nothing is written once DemoHost already owns a tournament.
 * All beatmap metadata below is fictional demo data.
 */
@Profile("dev")
@Component
@RequiredArgsConstructor
public class DevDataSeeder {
    private static final Logger log = LoggerFactory.getLogger(DevDataSeeder.class);

    private final TourneyProperties properties;
    private final TransactionTemplate tx;
    private final UserService userService;
    private final UserMapper userMapper;
    private final TournamentMapper tournamentMapper;
    private final TournamentStaffRoleMapper staffRoleMapper;
    private final RegistrationMapper registrationMapper;
    private final EntrantMapper entrantMapper;
    private final StageMapper stageMapper;
    private final MappoolMapper mappoolMapper;
    private final MappoolSlotMapper slotMapper;
    private final QualifierSessionMapper sessionMapper;
    private final QualifierScoreMapper scoreMapper;
    private final QualifierService qualifierService;
    private final BracketService bracketService;
    private final BracketMatchMapper matchMapper;
    private final TeamMapper teamMapper;
    private final TeamMemberMapper memberMapper;
    private final TeamJoinRequestMapper joinRequestMapper;
    private final DraftService draftService;
    private final DraftSessionMapper draftSessionMapper;
    private final CoachRegistrationMapper coachRegistrationMapper;
    private final GroupStageService groupStageService;
    private final SwissStageService swissStageService;
    private final BattleRoyaleService battleRoyaleService;
    private final BrRoomMapMapper brRoomMapMapper;
    private final IcpcService icpcService;
    private final IcpcConfigMapper icpcConfigMapper;
    private final OsuApiClient osuApiClient;

    private static final Map<Long, Integer> PLAYER_RANKS = Map.ofEntries(
            Map.entry(2001L, 1180), Map.entry(2002L, 2450), Map.entry(2003L, 3320), Map.entry(2004L, 4105),
            Map.entry(2005L, 5210), Map.entry(2006L, 6730), Map.entry(2007L, 8020), Map.entry(2008L, 9540),
            Map.entry(3001L, 420), Map.entry(3002L, 890), Map.entry(3003L, 1560));

    private static final String[][] ICPC_REAL_MAPS = {
            {"A", "555797", "158023", "UNDEAD CORPORATION", "Everything will freeze", "Time Freeze", "Ekoro", "8.04", "NM", "RANKED"},
            {"B", "2245774", "", "Padoru", "Padoru", "Gift", "Sotarks", "5.42", "HD", "RANKED"},
            {"C", "1351114", "636839", "KASAI HARDCORES", "Cycle Hit", "Home Run", "Worminators", "5.75", "FM", "RANKED"},
            {"D", "1762724", "842412", "Will Stetson", "Harumachi Clover (Swing Arrangement)", "Expert", "Sotarks", "4.75", "NM", "RANKED"},
            {"E", "129891", "39804", "xi", "FREEDOM DiVE", "FOUR DIMENSIONS", "Nakagawa-Kanon", "7.67", "HR", "RANKED"},
            {"F", "131891", "", "The Quick Brown Fox", "The Big Black", "WHO'S AFRAID OF THE BIG BLACK", "Blue Dragon", "6.80", "EZ", "RANKED"},
            {"G", "104229", "", "Team Nekokan", "Can't Defeat Airman", "Holy Shit! It's Airman!!", "Mismagius", "7.04", "NM", "RANKED"},
            {"H", "714001", "320118", "Reol", "No title", "Insane", "VINXIS", "4.38", "HD", "RANKED"},
            {"I", "1955170", "", "Konomi Kohara", "Chikatto Chika Chika", "Sotarks' 1+2 IQ", "Sotarks", "4.62", "NM", "RANKED"},
            {"J", "658127", "292301", "xi", "Blue Zenith", "FOUR DIMENSIONS", "Asphyxia", "7.57", "FM", "RANKED"},
            {"K", "1031991", "483254", "Imperial Circus Dead Decadence", "Yomi yori Kikoyu, Koukoku no Tou to Honoo no Shoujo.", "Kyouaku", "DoKito", "8.35", "NM", "LOVED"},
            {"L", "1860433", "", "Brian the Sun", "Lonely Go! (TV Size)", "Fiery's Extreme", "Nevo", "5.95", "DT", "RANKED"},
            {"M", "1846226", "", "dj TAKA", "quaver", "Extra", "Sotarks", "6.24", "HR", "RANKED"}
    };

    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        if (!properties.getDev().isSeedDemo()) {
            return;
        }
        try {
            if (userMapper.findByOsuUserId(DevAccountCatalog.DEMO_TOURNAMENT_CREATOR_ID)
                    .filter(host -> !tournamentMapper.findMine(host.getId()).isEmpty()).isPresent()) {
                return;
            }
            Map<Long, OsuModels.BeatmapInfo> liveIcpcMaps = prefetchIcpcBeatmaps();
            tx.executeWithoutResult(status -> seedInternal(liveIcpcMaps));
        } catch (RuntimeException ex) {
            log.warn("Dev demo seeding failed: {}", ex.getMessage(), ex);
        }
    }

    private Map<Long, OsuModels.BeatmapInfo> prefetchIcpcBeatmaps() {
        if (!osuApiClient.configured()) {
            log.info("osu! API credentials not configured; ICPC demo pool will use built-in real beatmap metadata");
            return Map.of();
        }
        Map<Long, OsuModels.BeatmapInfo> fetched = new HashMap<>();
        for (String[] m : ICPC_REAL_MAPS) {
            long beatmapId = Long.parseLong(m[1]);
            try {
                fetched.put(beatmapId, osuApiClient.getBeatmap(beatmapId));
            } catch (RuntimeException ex) {
                log.warn("Failed to fetch osu! beatmap {} from API v2, using fallback metadata: {}",
                        beatmapId, ex.getMessage());
            }
        }
        log.info("Prefetched {}/{} ICPC beatmaps from osu! API v2", fetched.size(), ICPC_REAL_MAPS.length);
        return fetched;
    }

    private void seedInternal(Map<Long, OsuModels.BeatmapInfo> liveIcpcMaps) {
        Map<Long, User> users = new LinkedHashMap<>();
        for (DevAccountCatalog.Account account : DevAccountCatalog.ACCOUNTS) {
            User user = userService.ensureUser(account.osuUserId(), account.username());
            Integer rank = PLAYER_RANKS.get(account.osuUserId());
            if (rank != null && user.getGlobalRank() == null) {
                user.setGlobalRank(rank);
                user.setCountryCode(account.osuUserId() % 2 == 0 ? "CN" : "JP");
                user.setPp(BigDecimal.valueOf(12000 - rank).max(BigDecimal.valueOf(1000)));
                userMapper.updateProfile(user);
            }
            users.put(account.osuUserId(), user);
        }
        User host = users.get(DevAccountCatalog.DEMO_TOURNAMENT_CREATOR_ID);
        if (!tournamentMapper.findMine(host.getId()).isEmpty()) {
            log.info("Dev demo data already present, skipping seeding");
            return;
        }
        seedSoloCup(users, host);
        seedTeamClash(users, host);
        seedDraftCup(users, host);
        seedCoachDraftCup(users, host);
        seedGroupSplitCup(users, host);
        seedSwissMajorCup(users, host);
        seedBattleRoyaleCup(users, host);
        seedIcpcMarathon(users, host, liveIcpcMaps);
        seedArchivedEvent(host);
        log.info("Dev demo data seeded");
    }

    private void seedSoloCup(Map<Long, User> users, User host) {
        Tournament t = baseTournament("Winter Star Cup 2026", Ruleset.OSU, TournamentFormat.SOLO_1V1, host);
        t.setDescription("""
                Tourney Manager 演示赛事：8 人个人赛，资格赛按 Z-Score 生成种子，淘汰赛为双败制（BO5）。
                使用右上角「登录」中的演示账号可体验选手报名、图池管理、资格赛成绩录入与裁判复核。
                """.strip());
        t.setStartDate(LocalDate.of(2026, 12, 20));
        t.setMinRank(1);
        t.setMaxRank(20000);
        t.setSeedingMethod(SeedingMethod.Z_SCORE);
        t.setBracketType(BracketType.DOUBLE_ELIMINATION);
        t.setStatus(TournamentStatus.QUALIFIERS);
        tournamentMapper.insert(t);
        grantDemoStaff(t.getId(), users, host);

        List<Entrant> entrants = new ArrayList<>();
        for (long osuId = 2001; osuId <= 2008; osuId++) {
            User player = users.get(osuId);
            Registration reg = new Registration();
            reg.setTournamentId(t.getId());
            reg.setUserId(player.getId());
            reg.setOsuUserId(osuId);
            reg.setUsername(player.getUsername());
            reg.setRankValue(PLAYER_RANKS.get(osuId));
            reg.setBadgeCount(osuId == 2001 ? 1 : 0);
            reg.setBwsScore(BwsCalculator.calculate(reg.getRankValue(), reg.getBadgeCount()));
            reg.setStatus(RegistrationStatus.PENDING);
            reg.setCaptainVolunteer(false);
            reg.setPlayerNote("");
            registrationMapper.insert(reg);
            reg.setStatus(RegistrationStatus.APPROVED);
            reg.setReviewNote("演示数据：自动通过");
            reg.setReviewedByUserId(host.getId());
            registrationMapper.review(reg, RegistrationStatus.PENDING);
            Entrant entrant = new Entrant();
            entrant.setTournamentId(t.getId());
            entrant.setKind("PLAYER");
            entrant.setRegistrationId(reg.getId());
            entrant.setOsuUserId(osuId);
            entrant.setDisplayName(player.getUsername());
            entrant.setStatus("ACTIVE");
            entrantMapper.insert(entrant);
            entrants.add(entrant);
        }

        Stage qualifiers = createStage(t.getId(), "Qualifiers", StageType.QUALIFIERS, 1);
        Mappool qPool = createPool(qualifiers, "Qualifiers Mappool", true);
        List<MappoolSlot> qSlots = List.of(
                slot(qPool, SlotCategory.NM, 1, 910001L, "Lumen Static", "Paper Lanterns", "Afterglow", "Kyouka", "5.12", 172, "174"),
                slot(qPool, SlotCategory.NM, 2, 910002L, "North Arcade", "Signal Bloom", "Extra", "Hoshino", "5.38", 145, "190"),
                slot(qPool, SlotCategory.HD, 1, 910003L, "Velvet Index", "Quiet Thunder", "Insane", "Rokuro", "5.05", 158, "168"),
                slot(qPool, SlotCategory.HR, 1, 910004L, "Tidewire", "Glass Harbor", "Expert", "Mareno", "5.21", 131, "182"),
                slot(qPool, SlotCategory.DT, 1, 910005L, "Cobalt Avenue", "Overdrive Letters", "Hard", "Seika", "5.44", 120, "160"));
        QualifierSession session = new QualifierSession();
        session.setTournamentId(t.getId());
        session.setStageId(qualifiers.getId());
        session.setName("Qualifier Lobby A");
        session.setStatus(QualifierSessionStatus.COMPLETED);
        session.setPlayedAt(LocalDateTime.of(2026, 12, 14, 20, 0));
        session.setCreatedByUserId(users.get(1004L).getId());
        session.setMpLink("https://osu.ppy.sh/community/matches/100000001");
        session.setMpMatchId(100000001L);
        sessionMapper.insert(session);
        int playerIndex = 0;
        for (Entrant entrant : entrants) {
            int slotIndex = 0;
            for (MappoolSlot slot : qSlots) {
                long base = 960_000L - playerIndex * 27_500L;
                long wiggle = ((playerIndex * 37L + slotIndex * 53L) % 9) * 6_100L;
                QualifierScore score = new QualifierScore();
                score.setTournamentId(t.getId());
                score.setStageId(qualifiers.getId());
                score.setSessionId(session.getId());
                score.setEntrantId(entrant.getId());
                score.setSlotId(slot.getId());
                score.setScoreValue(Math.max(120_000L, base - wiggle + slotIndex * 4_000L));
                score.setAccuracy(BigDecimal.valueOf(99.2 - playerIndex * 0.45 - slotIndex * 0.1).setScale(4, java.math.RoundingMode.HALF_UP));
                score.setMaxCombo(900 + slotIndex * 120 - playerIndex * 7);
                score.setMods(slot.getCategory() == SlotCategory.NM ? "NM" : slot.getCategory().name());
                score.setSource("MANUAL");
                scoreMapper.insert(score);
                slotIndex++;
            }
            playerIndex++;
        }
        qualifierService.generateSeedingUnchecked(t, qualifiers.getId(), SeedingMethod.Z_SCORE);

        tournamentMapper.updateStatus(t.getId(), TournamentStatus.QUALIFIERS, TournamentStatus.BRACKET);
        Tournament bracketReady = tournamentMapper.findById(t.getId()).orElseThrow();
        bracketService.generateUnchecked(bracketReady, new BracketService.GenerateCommand(BracketType.DOUBLE_ELIMINATION, false, 5));

        Stage qf = stageMapper.findByTournamentAndType(t.getId(), StageType.QF.name()).orElseThrow();
        Mappool qfPool = mappoolMapper.findByStageId(qf.getId()).orElseThrow();
        qfPool.setName("Quarterfinals Mappool");
        qfPool.setDescription("演示图池：QF / 败者组首轮共用");
        mappoolMapper.update(qfPool);
        List<MappoolSlot> qfSlots = List.of(
                slot(qfPool, SlotCategory.NM, 1, 920001L, "Amber Relay", "Morning Static", "Lunatic", "Hoshino", "5.62", 168, "178"),
                slot(qfPool, SlotCategory.NM, 2, 920002L, "Kite & Copper", "Neon Ferry", "Extra", "Kyouka", "5.71", 140, "200"),
                slot(qfPool, SlotCategory.NM, 3, 920003L, "Orbit Club", "Small Planet Waltz", "Expert", "Mareno", "5.55", 182, "150"),
                slot(qfPool, SlotCategory.HD, 1, 920004L, "Paperplane Theory", "Low Tide", "Insane", "Seika", "5.40", 151, "172"),
                slot(qfPool, SlotCategory.HD, 2, 920005L, "Saffron Line", "Static Bloom", "Extra", "Rokuro", "5.48", 133, "184"),
                slot(qfPool, SlotCategory.HR, 1, 920006L, "Delta Garden", "Gravity Postcard", "Expert", "Hoshino", "5.50", 126, "176"),
                slot(qfPool, SlotCategory.HR, 2, 920007L, "Mono Harbor", "Red Signal", "Insane", "Kyouka", "5.36", 140, "188"),
                slot(qfPool, SlotCategory.DT, 1, 920008L, "Juniper Loop", "Fast Lights", "Hard", "Mareno", "5.66", 119, "165"),
                slot(qfPool, SlotCategory.DT, 2, 920009L, "Night Market", "Tin Comet", "Insane", "Seika", "5.80", 104, "170"),
                slot(qfPool, SlotCategory.FM, 1, 920010L, "Hollow Pier", "Weather Report", "Expert", "Rokuro", "5.58", 150, "180"),
                slot(qfPool, SlotCategory.TB, 1, 920011L, "Starboard", "The Last Ferry", "Finale", "Kyouka", "6.21", 248, "186"));
        qfPool.setPublished(true);
        qfPool.setPublishedAt(LocalDateTime.now());
        mappoolMapper.updatePublished(qfPool);

        List<BracketMatch> firstRound = matchMapper.findByTournament(t.getId()).stream()
                .filter(m -> m.getSection() == BracketSection.WINNERS && m.getRoundNumber() == 1)
                .sorted(Comparator.comparing(BracketMatch::getMatchNumber))
                .toList();
        LocalDateTime schedule = LocalDateTime.of(2026, 12, 20, 19, 0);
        for (BracketMatch match : firstRound) {
            match.setScheduledAt(schedule);
            matchMapper.update(match);
            schedule = schedule.plusHours(1);
        }
        // Match 1: completed 3-1 for the higher seed.
        BracketMatch m1 = bracketService.requireMatch(firstRound.get(0).getId());
        bracketService.startUnchecked(m1);
        playGame(m1, qfSlots.get(0), 912_330, 884_120, null);
        playGame(m1, qfSlots.get(5), 790_440, 801_900, null);
        playGame(m1, qfSlots.get(3), 905_100, 870_550, null);
        playGame(m1, qfSlots.get(7), 855_400, 812_330, null);
        bracketService.finalizeUnchecked(bracketService.requireMatch(m1.getId()));
        // Match 2: live with a disconnect awaiting referee ruling.
        BracketMatch m2 = bracketService.requireMatch(firstRound.get(1).getId());
        m2.setMpLink("https://osu.ppy.sh/community/matches/100000102");
        matchMapper.update(m2);
        bracketService.startUnchecked(bracketService.requireMatch(m2.getId()));
        BracketMatch live = bracketService.requireMatch(m2.getId());
        playGame(live, qfSlots.get(1), 834_200, 851_770, null);
        live = bracketService.requireMatch(m2.getId());
        playGame(live, qfSlots.get(6), 802_010, 766_400, null);
        live = bracketService.requireMatch(m2.getId());
        bracketService.addGameUnchecked(live, new BracketService.GameCommand(qfSlots.get(9).getId(), null, null, "HD",
                612_000L, 0L, null, GameStatus.DISCONNECT_REVIEW, "对手第 40 秒掉线，待裁判裁定"));
    }

    private void playGame(BracketMatch match, MappoolSlot slot, long s1, long s2, String mods) {
        BracketMatch fresh = bracketService.requireMatch(match.getId());
        if (fresh.getStatus() != MatchStatus.LIVE) {
            return;
        }
        bracketService.addGameUnchecked(fresh, new BracketService.GameCommand(slot.getId(), null, null,
                mods == null ? slot.getCategory().name() : mods, s1, s2, null, GameStatus.ACTIVE, ""));
    }

    private void seedTeamClash(Map<Long, User> users, User host) {
        Tournament t = baseTournament("Spring Team Clash", Ruleset.OSU, TournamentFormat.TEAM_PREMADE, host);
        t.setDescription("自由组队 2–3 人战队赛演示：队长建队、邀请/申请入队、整队提交审核与名单公示。");
        t.setStartDate(LocalDate.of(2027, 3, 14));
        t.setTeamMinSize(2);
        t.setTeamMaxSize(3);
        t.setRegistrationOpensAt(LocalDateTime.of(2026, 12, 1, 0, 0));
        t.setRegistrationClosesAt(LocalDateTime.of(2027, 2, 28, 23, 59));
        t.setSeedingMethod(SeedingMethod.AVG_RANK);
        t.setBracketType(BracketType.SINGLE_ELIMINATION);
        t.setStatus(TournamentStatus.REGISTRATION);
        t.setCoachEnabled(true);
        tournamentMapper.insert(t);
        grantDemoStaff(t.getId(), users, host);

        Team comet = team(t.getId(), "Comet Club", "CMT", users.get(2005L), TeamStatus.PENDING);
        addMember(comet, users.get(2005L), TeamMemberRole.CAPTAIN, TeamMemberStatus.ACTIVE, null);
        addMember(comet, users.get(2006L), TeamMemberRole.MEMBER, TeamMemberStatus.ACTIVE, users.get(2005L));
        comet.setStatus(TeamStatus.APPROVED);
        comet.setReviewNote("演示数据：已通过");
        comet.setReviewedByUserId(host.getId());
        teamMapper.review(comet);
        Entrant entrant = new Entrant();
        entrant.setTournamentId(t.getId());
        entrant.setKind("TEAM");
        entrant.setTeamId(comet.getId());
        entrant.setDisplayName(comet.getName());
        entrant.setStatus("ACTIVE");
        entrantMapper.insert(entrant);

        // Seed coaches: CoachRen approved & bound to Comet Club, CoachKira approved unbound, CoachSaki pending.
        CoachRegistration coachRen = seedCoachRegistration(t.getId(), users.get(3001L), host.getId(),
                RegistrationStatus.APPROVED, "多年 OWC 战术复盘与图池 BP 经验。");
        teamMapper.updateCoach(comet.getId(), users.get(3001L).getId(), coachRen.getId());
        seedCoachRegistration(t.getId(), users.get(3002L), host.getId(),
                RegistrationStatus.APPROVED, "擅长带新人战队，擅长 HD/HR 赛前训练。");
        seedCoachRegistration(t.getId(), users.get(3003L), host.getId(),
                RegistrationStatus.PENDING, "申请担任教练，周末晚均可带队。");

        Team aurora = team(t.getId(), "Aurora Line", "AUR", users.get(2001L), TeamStatus.PENDING);
        addMember(aurora, users.get(2001L), TeamMemberRole.CAPTAIN, TeamMemberStatus.ACTIVE, null);
        addMember(aurora, users.get(2003L), TeamMemberRole.MEMBER, TeamMemberStatus.ACTIVE, users.get(2001L));
        TeamJoinRequest request = new TeamJoinRequest();
        request.setTeamId(aurora.getId());
        User kaito = users.get(2007L);
        request.setUserId(kaito.getId());
        request.setOsuUserId(kaito.getOsuUserId());
        request.setUsername(kaito.getUsername());
        request.setMessage("想加入 Aurora，周末晚上都有空。");
        request.setStatus(JoinRequestStatus.PENDING);
        joinRequestMapper.insert(request);

        Team nightfall = team(t.getId(), "Nightfall", "NTF", users.get(2002L), TeamStatus.DRAFT);
        addMember(nightfall, users.get(2002L), TeamMemberRole.CAPTAIN, TeamMemberStatus.ACTIVE, null);
        addMember(nightfall, users.get(2004L), TeamMemberRole.MEMBER, TeamMemberStatus.INVITED, users.get(2002L));
    }

    private void seedDraftCup(Map<Long, User> users, User host) {
        Tournament t = baseTournament("Summer Snake Draft 2026", Ruleset.OSU, TournamentFormat.TEAM_DRAFT, host);
        t.setDraftTiming(DraftTiming.AFTER_QUALIFIERS);
        t.setDraftMode(DraftMode.CAPTAIN);
        t.setCoachEnabled(false);
        t.setDescription("""
                蛇形选秀演示赛事（资格赛后选秀）：8 名选手先打个人资格赛定级，再由队长按蛇形顺位挑选队友成队（2–3 人）。
                当前选秀进行中（LIVE），第 1 顺位 Solar Flare 已完成选人，轮到第 2 顺位 Cobalt Pulse（Haru / 2002）选人。
                """.strip());
        t.setStartDate(LocalDate.of(2027, 6, 12));
        t.setTeamMinSize(2);
        t.setTeamMaxSize(3);
        t.setMinRank(1);
        t.setMaxRank(20000);
        t.setSeedingMethod(SeedingMethod.Z_SCORE);
        t.setBracketType(BracketType.SINGLE_ELIMINATION);
        t.setStatus(TournamentStatus.QUALIFIERS);
        tournamentMapper.insert(t);
        grantDemoStaff(t.getId(), users, host);

        Map<Long, Registration> regByOsuId = new LinkedHashMap<>();
        List<Entrant> entrants = new ArrayList<>();
        for (long osuId = 2001; osuId <= 2008; osuId++) {
            User player = users.get(osuId);
            Registration reg = new Registration();
            reg.setTournamentId(t.getId());
            reg.setUserId(player.getId());
            reg.setOsuUserId(osuId);
            reg.setUsername(player.getUsername());
            reg.setRankValue(PLAYER_RANKS.get(osuId));
            reg.setBadgeCount(osuId == 2001 ? 1 : 0);
            reg.setBwsScore(BwsCalculator.calculate(reg.getRankValue(), reg.getBadgeCount()));
            reg.setStatus(RegistrationStatus.PENDING);
            reg.setCaptainVolunteer(osuId <= 2004);
            reg.setPlayerNote(osuId <= 2004 ? "愿意担任队长，周末晚均可参加。" : "擅长 HD/HR 槽位。");
            registrationMapper.insert(reg);
            reg.setStatus(RegistrationStatus.APPROVED);
            reg.setReviewNote("演示数据：自动通过");
            reg.setReviewedByUserId(host.getId());
            registrationMapper.review(reg, RegistrationStatus.PENDING);
            regByOsuId.put(osuId, reg);

            Entrant entrant = new Entrant();
            entrant.setTournamentId(t.getId());
            entrant.setKind("PLAYER");
            entrant.setRegistrationId(reg.getId());
            entrant.setOsuUserId(osuId);
            entrant.setDisplayName(player.getUsername());
            entrant.setStatus("ACTIVE");
            entrantMapper.insert(entrant);
            entrants.add(entrant);
        }

        Stage qualifiers = createStage(t.getId(), "Qualifiers", StageType.QUALIFIERS, 1);
        Mappool qPool = createPool(qualifiers, "Qualifiers Mappool", true);
        List<MappoolSlot> qSlots = List.of(
                slot(qPool, SlotCategory.NM, 1, 930001L, "Prism Harbor", "Summer Ticket", "Extra", "Kyouka", "5.30", 160, "178"),
                slot(qPool, SlotCategory.HD, 1, 930002L, "Glass Signal", "Night Ferry", "Insane", "Rokuro", "5.18", 148, "172"),
                slot(qPool, SlotCategory.HR, 1, 930003L, "Amber Field", "High Tide", "Expert", "Hoshino", "5.42", 136, "185"),
                slot(qPool, SlotCategory.DT, 1, 930004L, "Volt Express", "Rapid Line", "Hard", "Seika", "5.51", 118, "164"));
        QualifierSession session = new QualifierSession();
        session.setTournamentId(t.getId());
        session.setStageId(qualifiers.getId());
        session.setName("Draft Qualifier Lobby A");
        session.setStatus(QualifierSessionStatus.COMPLETED);
        session.setPlayedAt(LocalDateTime.of(2027, 6, 5, 20, 0));
        session.setCreatedByUserId(users.get(1004L).getId());
        session.setMpLink("https://osu.ppy.sh/community/matches/100000201");
        session.setMpMatchId(100000201L);
        sessionMapper.insert(session);
        int playerIndex = 0;
        for (Entrant entrant : entrants) {
            int slotIndex = 0;
            for (MappoolSlot slot : qSlots) {
                long base = 945_000L - playerIndex * 24_000L;
                long wiggle = ((playerIndex * 29L + slotIndex * 41L) % 7) * 5_500L;
                QualifierScore score = new QualifierScore();
                score.setTournamentId(t.getId());
                score.setStageId(qualifiers.getId());
                score.setSessionId(session.getId());
                score.setEntrantId(entrant.getId());
                score.setSlotId(slot.getId());
                score.setScoreValue(Math.max(150_000L, base - wiggle + slotIndex * 3_500L));
                score.setAccuracy(BigDecimal.valueOf(99.0 - playerIndex * 0.4 - slotIndex * 0.12)
                        .setScale(4, java.math.RoundingMode.HALF_UP));
                score.setMaxCombo(850 + slotIndex * 110 - playerIndex * 12);
                score.setMods(slot.getCategory() == SlotCategory.NM ? "NM" : slot.getCategory().name());
                score.setSource("MANUAL");
                scoreMapper.insert(score);
                slotIndex++;
            }
            playerIndex++;
        }
        qualifierService.generateSeedingUnchecked(t, qualifiers.getId(), SeedingMethod.Z_SCORE);

        draftService.addCaptainUnchecked(t, new DraftService.AddCaptainCommand(
                regByOsuId.get(2001L).getId(), null, "Solar Flare", "SLR", "演示选秀战队 #1"), host.getId());
        draftService.addCaptainUnchecked(t, new DraftService.AddCaptainCommand(
                regByOsuId.get(2002L).getId(), null, "Cobalt Pulse", "CBP", "演示选秀战队 #2"), host.getId());
        DraftSession draftSession = draftSessionMapper.findByTournamentId(t.getId()).orElseThrow();
        draftSession.setRosterSize(3);
        draftSessionMapper.update(draftSession);
        draftService.startUnchecked(t);
        // Pick #1 completed by captain 2001; Pick #2 is on the clock for captain 2002 (KuroHane).
        draftService.makePickUnchecked(t, regByOsuId.get(2003L).getId(), users.get(2001L).getId(), false);
    }

    private void seedCoachDraftCup(Map<Long, User> users, User host) {
        Tournament t = baseTournament("Autumn Coach Draft 2026", Ruleset.OSU, TournamentFormat.TEAM_DRAFT, host);
        t.setDraftTiming(DraftTiming.BEFORE_QUALIFIERS);
        t.setDraftMode(DraftMode.COACH);
        t.setCoachEnabled(true);
        t.setDescription("""
                教练选秀演示赛事（资格赛前选秀）：2 位非参赛教练 CoachRen / CoachKira 按蛇形顺位从 6 名选手中组建 3 人战队。
                当前选秀进行中（LIVE），CoachRen 已完成第 1 顺位选人（AoiSora 自动设为场上队长），轮到 CoachKira（3002）选人。
                """.strip());
        t.setStartDate(LocalDate.of(2027, 9, 18));
        t.setTeamMinSize(2);
        t.setTeamMaxSize(3);
        t.setMinRank(1);
        t.setMaxRank(20000);
        t.setSeedingMethod(SeedingMethod.Z_SCORE);
        t.setBracketType(BracketType.SINGLE_ELIMINATION);
        t.setStatus(TournamentStatus.REGISTRATION);
        tournamentMapper.insert(t);
        grantDemoStaff(t.getId(), users, host);

        Map<Long, Registration> regByOsuId = new LinkedHashMap<>();
        for (long osuId = 2001; osuId <= 2006; osuId++) {
            User player = users.get(osuId);
            Registration reg = new Registration();
            reg.setTournamentId(t.getId());
            reg.setUserId(player.getId());
            reg.setOsuUserId(osuId);
            reg.setUsername(player.getUsername());
            reg.setRankValue(PLAYER_RANKS.get(osuId));
            reg.setBadgeCount(osuId == 2001 ? 1 : 0);
            reg.setBwsScore(BwsCalculator.calculate(reg.getRankValue(), reg.getBadgeCount()));
            reg.setStatus(RegistrationStatus.PENDING);
            reg.setCaptainVolunteer(false);
            reg.setPlayerNote(osuId % 2 == 0 ? "主打 HD/FM，配合度高。" : "主打 NM/HR，稳定性佳。");
            registrationMapper.insert(reg);
            reg.setStatus(RegistrationStatus.APPROVED);
            reg.setReviewNote("演示数据：自动通过");
            reg.setReviewedByUserId(host.getId());
            registrationMapper.review(reg, RegistrationStatus.PENDING);
            regByOsuId.put(osuId, reg);
        }

        CoachRegistration coachRenReg = seedCoachRegistration(t.getId(), users.get(3001L), host.getId(),
                RegistrationStatus.APPROVED, "注重基本功与临场 BP。");
        CoachRegistration coachKiraReg = seedCoachRegistration(t.getId(), users.get(3002L), host.getId(),
                RegistrationStatus.APPROVED, "偏爱均衡型阵容与节奏图储备。");

        draftService.addCaptainUnchecked(t, new DraftService.AddCaptainCommand(
                null, coachRenReg.getId(), "Crimson Tactics", "CRM", "演示教练选秀战队 #1"), host.getId());
        draftService.addCaptainUnchecked(t, new DraftService.AddCaptainCommand(
                null, coachKiraReg.getId(), "Emerald Mind", "EMR", "演示教练选秀战队 #2"), host.getId());
        DraftSession draftSession = draftSessionMapper.findByTournamentId(t.getId()).orElseThrow();
        draftSession.setRosterSize(3);
        draftSessionMapper.update(draftSession);
        draftService.startUnchecked(t);
        // Pick #1 completed by CoachRen (3001) picking AoiSora (2001) as playing captain; Pick #2 on the clock for CoachKira (3002).
        draftService.makePickUnchecked(t, regByOsuId.get(2001L).getId(), users.get(3001L).getId(), false);
    }

    private CoachRegistration seedCoachRegistration(long tournamentId, User coachUser, long hostId,
                                                    RegistrationStatus status, String note) {
        CoachRegistration reg = new CoachRegistration();
        reg.setTournamentId(tournamentId);
        reg.setUserId(coachUser.getId());
        reg.setOsuUserId(coachUser.getOsuUserId());
        reg.setUsername(coachUser.getUsername());
        reg.setRankValue(PLAYER_RANKS.get(coachUser.getOsuUserId()));
        reg.setCoachNote(note);
        reg.setStatus(RegistrationStatus.PENDING);
        coachRegistrationMapper.insert(reg);
        if (status != RegistrationStatus.PENDING) {
            reg.setStatus(status);
            reg.setReviewNote("演示数据：自动通过");
            reg.setReviewedByUserId(hostId);
            coachRegistrationMapper.review(reg);
        }
        return reg;
    }

    private void seedGroupSplitCup(Map<Long, User> users, User host) {
        Tournament t = baseTournament("MP5 S24 Group Clash", Ruleset.OSU, TournamentFormat.SOLO_1V1, host);
        t.setPrelimFormat(PrelimFormat.GROUP_STAGE);
        t.setBracketType(BracketType.SPLIT_DOUBLE_ELIMINATION);
        t.setGrandFinalResetEnabled(false);
        t.setSeedingMethod(SeedingMethod.Z_SCORE);
        t.setDescription("""
                MP5 S24 赛制演示：10 人分 2×5 小组单循环（Bo9，5-4 险胜 2:1 积分，其余 3:0，双图池按相邻/相间签位切换）。
                每组前 2 晋级胜者组、3–4 名进败者组、第 5 名淘汰 → 8 强分层双败（总决赛单场无重置）。
                """.strip());
        t.setStartDate(LocalDate.of(2027, 4, 10));
        t.setMinRank(1);
        t.setMaxRank(30000);
        t.setStatus(TournamentStatus.QUALIFIERS);
        tournamentMapper.insert(t);
        grantDemoStaff(t.getId(), users, host);

        String[] names = {"Aether", "Boreal", "Cipher", "Dusk", "Echelon", "Fable", "Glyph", "Halcyon", "Iris", "Juno"};
        List<Entrant> entrants = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            long osuId = 4101L + i;
            User p = userService.ensureUser(osuId, names[i]);
            p.setGlobalRank(1200 + i * 450);
            p.setCountryCode(i % 2 == 0 ? "CN" : "JP");
            p.setPp(BigDecimal.valueOf(6200 - i * 180));
            userMapper.updateProfile(p);
            Registration reg = seedApprovedSoloReg(t.getId(), p, host.getId(), 1200 + i * 450, 0);
            Entrant e = new Entrant();
            e.setTournamentId(t.getId());
            e.setKind("PLAYER");
            e.setRegistrationId(reg.getId());
            e.setOsuUserId(osuId);
            e.setDisplayName(names[i]);
            e.setSeedValue(i + 1);
            e.setStatus("ACTIVE");
            entrantMapper.insert(e);
            entrants.add(e);
        }

        Stage g1 = createStage(t.getId(), "Group Pool 1", StageType.GROUP_1, 1);
        Mappool g1Pool = createPool(g1, "Group Pool 1 Mappool", true);
        slot(g1Pool, SlotCategory.NM, 1, 940001L, "Echo Harbor", "Blue Print", "Extra", "Kyouka", "5.35", 162, "176");
        slot(g1Pool, SlotCategory.HD, 1, 940002L, "Night Bell", "Silver Mist", "Insane", "Rokuro", "5.22", 148, "170");
        slot(g1Pool, SlotCategory.HR, 1, 940003L, "Crimson Leaf", "Redline", "Expert", "Hoshino", "5.40", 136, "184");
        slot(g1Pool, SlotCategory.DT, 1, 940004L, "Skyline Pop", "Dash 99", "Hard", "Seika", "5.48", 118, "164");
        slot(g1Pool, SlotCategory.TB, 1, 940005L, "Final Station", "Departure", "Finale", "Mareno", "5.85", 224, "182");

        Stage g2 = createStage(t.getId(), "Group Pool 2", StageType.GROUP_2, 2);
        Mappool g2Pool = createPool(g2, "Group Pool 2 Mappool", true);
        slot(g2Pool, SlotCategory.NM, 1, 940011L, "Amber Rail", "Sunset Loop", "Extra", "Kyouka", "5.38", 168, "180");
        slot(g2Pool, SlotCategory.HD, 1, 940012L, "Quiet Tide", "Glass Wave", "Insane", "Rokuro", "5.25", 150, "168");
        slot(g2Pool, SlotCategory.HR, 1, 940013L, "Iron Wind", "Drift", "Expert", "Hoshino", "5.44", 132, "188");
        slot(g2Pool, SlotCategory.DT, 1, 940014L, "Mint Express", "Blink", "Hard", "Seika", "5.52", 112, "166");
        slot(g2Pool, SlotCategory.TB, 1, 940015L, "Star Compass", "Horizon", "Finale", "Mareno", "5.90", 230, "186");

        groupStageService.assignUnchecked(t, new GroupStageService.AssignCommand(GroupAssignMode.SNAKE_SEED, null));
        groupStageService.generateMatchesUnchecked(t);

        // Complete all 20 group matches deterministically, including several 5-4 close matches (2-1 pts).
        List<BracketMatch> gMatches = matchMapper.findBySection(t.getId(), BracketSection.GROUP.name());
        Map<Long, Integer> seedOf = new HashMap<>();
        entrants.forEach(e -> seedOf.put(e.getId(), e.getSeedValue()));
        int idx = 0;
        for (BracketMatch m : gMatches) {
            int sA = seedOf.getOrDefault(m.getEntrant1Id(), 99);
            int sB = seedOf.getOrDefault(m.getEntrant2Id(), 99);
            boolean close = (idx % 4 == 1);
            boolean upset = (idx == 3 || idx == 12);
            boolean aWins = upset ? sA > sB : sA < sB;
            int wScore = 5;
            int lScore = close ? 4 : (idx % 3 == 0 ? 2 : 3);
            m.setEntrant1Score(aWins ? wScore : lScore);
            m.setEntrant2Score(aWins ? lScore : wScore);
            m.setWinnerEntrantId(aWins ? m.getEntrant1Id() : m.getEntrant2Id());
            m.setStatus(MatchStatus.COMPLETED);
            m.setStartedAt(LocalDateTime.of(2027, 4, 1, 20, 0).plusHours(idx));
            m.setCompletedAt(LocalDateTime.of(2027, 4, 1, 20, 45).plusHours(idx));
            matchMapper.update(m);
            idx++;
        }

        // Transition to BRACKET and generate 8-player SPLIT_DOUBLE_ELIMINATION knockout!
        tournamentMapper.updateStatus(t.getId(), TournamentStatus.QUALIFIERS, TournamentStatus.BRACKET);
        Tournament bracketReady = tournamentMapper.findById(t.getId()).orElseThrow();
        bracketService.generateUnchecked(bracketReady,
                new BracketService.GenerateCommand(BracketType.SPLIT_DOUBLE_ELIMINATION, false, 11, false));

        Stage sf = stageMapper.findByTournamentAndType(t.getId(), StageType.SF.name()).orElse(null);
        if (sf != null) {
            Mappool sfPool = mappoolMapper.findByStageId(sf.getId()).orElse(null);
            if (sfPool != null) {
                slot(sfPool, SlotCategory.NM, 1, 940021L, "Cobalt Dream", "Signal Tower", "Extra", "Kyouka", "5.65", 174, "180");
                slot(sfPool, SlotCategory.HD, 1, 940022L, "Mirror City", "Fade", "Insane", "Rokuro", "5.52", 155, "172");
                slot(sfPool, SlotCategory.HR, 1, 940023L, "Flash Point", "Spark", "Expert", "Hoshino", "5.70", 140, "190");
                slot(sfPool, SlotCategory.TB, 1, 940024L, "Last Encore", "Volt Sky", "Finale", "Mareno", "6.10", 240, "188");
                sfPool.setPublished(true);
                sfPool.setPublishedAt(LocalDateTime.now());
                mappoolMapper.updatePublished(sfPool);
            }
        }
        List<BracketMatch> wbSf = matchMapper.findBySection(t.getId(), BracketSection.WINNERS.name()).stream()
                .filter(m -> m.getRoundNumber() == 1)
                .sorted(Comparator.comparingInt(BracketMatch::getMatchNumber))
                .toList();
        if (wbSf.size() >= 2) {
            BracketMatch m1 = wbSf.get(0);
            m1.setStatus(MatchStatus.COMPLETED);
            m1.setEntrant1Score(6);
            m1.setEntrant2Score(3);
            m1.setWinnerEntrantId(m1.getEntrant1Id());
            m1.setCompletedAt(LocalDateTime.of(2027, 4, 10, 21, 0));
            matchMapper.update(m1);
            // Manually place winner into W-2-1 and loser into L-2-2 (matching cross-wire)
            if (m1.getNextMatchId() != null) {
                matchMapper.fillSlot1(m1.getNextMatchId(), m1.getEntrant1Id());
            }
            if (m1.getLoserNextMatchId() != null) {
                if (Integer.valueOf(2).equals(m1.getLoserNextMatchSlot())) {
                    matchMapper.fillSlot2(m1.getLoserNextMatchId(), m1.getEntrant2Id());
                } else {
                    matchMapper.fillSlot1(m1.getLoserNextMatchId(), m1.getEntrant2Id());
                }
            }
            BracketMatch m2 = wbSf.get(1);
            m2.setStatus(MatchStatus.LIVE);
            m2.setEntrant1Score(4);
            m2.setEntrant2Score(4);
            m2.setStartedAt(LocalDateTime.of(2027, 4, 10, 21, 30));
            matchMapper.update(m2);
        }
    }

    private void seedSwissMajorCup(Map<Long, User> users, User host) {
        Tournament t = baseTournament("MP5 Xronicle Major 2026", Ruleset.OSU, TournamentFormat.SOLO_1V1, host);
        t.setPrelimFormat(PrelimFormat.SWISS);
        t.setBracketType(BracketType.SPLIT_DOUBLE_ELIMINATION);
        t.setGrandFinalResetEnabled(false);
        t.setSeedingMethod(SeedingMethod.Z_SCORE);
        t.setDescription("""
                CS Major / MP5 Xronicle 赛制演示：16 强瑞士轮（Bo9，3 胜晋级 / 3 负淘汰，R1–R2 图池一 / R3–R5 图池二）。
                当前第 4 轮进行中，可直接查看 3-0 晋级池、2-1 / 1-2 活跃桶及 0-3 淘汰池，前 4 进胜者组、5–8 进败者组。
                """.strip());
        t.setStartDate(LocalDate.of(2027, 5, 22));
        t.setMinRank(1);
        t.setMaxRank(30000);
        t.setStatus(TournamentStatus.QUALIFIERS);
        tournamentMapper.insert(t);
        grantDemoStaff(t.getId(), users, host);

        String[] names = {
                "Kestrel", "Vesper", "Orchid", "Quartz", "Nimbus", "Sable", "Talon", "Zenith",
                "Lark", "Marrow", "Onyx", "Pylon", "Rivet", "Strata", "Tempo", "Umbra"
        };
        for (int i = 0; i < names.length; i++) {
            long osuId = 4201L + i;
            User p = userService.ensureUser(osuId, names[i]);
            p.setGlobalRank(800 + i * 320);
            p.setCountryCode(i % 2 == 0 ? "CN" : "TW");
            p.setPp(BigDecimal.valueOf(7000 - i * 160));
            userMapper.updateProfile(p);
            Registration reg = seedApprovedSoloReg(t.getId(), p, host.getId(), 800 + i * 320, 0);
            Entrant e = new Entrant();
            e.setTournamentId(t.getId());
            e.setKind("PLAYER");
            e.setRegistrationId(reg.getId());
            e.setOsuUserId(osuId);
            e.setDisplayName(names[i]);
            e.setSeedValue(i + 1);
            e.setStatus("ACTIVE");
            entrantMapper.insert(e);
        }

        Stage s1 = createStage(t.getId(), "Swiss Pool 1", StageType.SWISS_1, 1);
        Mappool p1 = createPool(s1, "Swiss Pool 1 Mappool", true);
        slot(p1, SlotCategory.NM, 1, 950001L, "Paper Pulse", "Northwind", "Extra", "Kyouka", "5.32", 158, "175");
        slot(p1, SlotCategory.HD, 1, 950002L, "Soft Static", "Lantern", "Insane", "Rokuro", "5.20", 142, "168");
        slot(p1, SlotCategory.HR, 1, 950003L, "Grid Lock", "Apex", "Expert", "Hoshino", "5.41", 134, "186");
        slot(p1, SlotCategory.DT, 1, 950004L, "Sprint 88", "Neon Run", "Hard", "Seika", "5.49", 116, "162");
        slot(p1, SlotCategory.TB, 1, 950005L, "Crossroads", "Final Turn", "Finale", "Mareno", "5.88", 220, "180");

        Stage s2 = createStage(t.getId(), "Swiss Pool 2", StageType.SWISS_2, 2);
        Mappool p2 = createPool(s2, "Swiss Pool 2 Mappool", true);
        slot(p2, SlotCategory.NM, 1, 950011L, "Signal Arc", "Afterdark", "Extra", "Kyouka", "5.46", 164, "182");
        slot(p2, SlotCategory.HD, 1, 950012L, "Fade Line", "Echoes", "Insane", "Rokuro", "5.33", 148, "174");
        slot(p2, SlotCategory.HR, 1, 950013L, "Steel Echo", "Overclock", "Expert", "Hoshino", "5.54", 130, "192");
        slot(p2, SlotCategory.DT, 1, 950014L, "Jetstream", "Velocity", "Hard", "Seika", "5.62", 110, "168");
        slot(p2, SlotCategory.TB, 1, 950015L, "Daybreak", "Last Mile", "Finale", "Mareno", "6.02", 236, "188");

        swissStageService.startUnchecked(t);
        // Complete Rounds 1..3 so we have 3-0 Advanced (2), 2-1 Active (6), 1-2 Active (6), 0-3 Eliminated (2)!
        for (int round = 1; round <= 3; round++) {
            int finalRound = round;
            List<BracketMatch> rm = matchMapper.findBySection(t.getId(), BracketSection.SWISS.name()).stream()
                    .filter(m -> m.getRoundNumber() == finalRound && !m.getStatus().terminal())
                    .toList();
            for (int i = 0; i < rm.size(); i++) {
                BracketMatch m = rm.get(i);
                boolean aWins = (i + round) % 4 != 2;
                int lScore = (i % 3 == 0) ? 4 : 2;
                m.setEntrant1Score(aWins ? 5 : lScore);
                m.setEntrant2Score(aWins ? lScore : 5);
                m.setWinnerEntrantId(aWins ? m.getEntrant1Id() : m.getEntrant2Id());
                m.setStatus(MatchStatus.COMPLETED);
                m.setCompletedAt(LocalDateTime.of(2027, 5, 1 + round * 3, 21, 0).plusMinutes(i * 15L));
                matchMapper.update(m);
            }
            swissStageService.pairNextRoundUnchecked(t);
        }
        // Mark one Round 4 match LIVE for extra realism
        List<BracketMatch> r4 = matchMapper.findBySection(t.getId(), BracketSection.SWISS.name()).stream()
                .filter(m -> m.getRoundNumber() == 4)
                .toList();
        if (!r4.isEmpty()) {
            BracketMatch live = r4.get(0);
            live.setStatus(MatchStatus.LIVE);
            live.setEntrant1Score(3);
            live.setEntrant2Score(2);
            live.setStartedAt(LocalDateTime.of(2027, 5, 14, 20, 0));
            matchMapper.update(live);
        }
    }

    private Registration seedApprovedSoloReg(long tournamentId, User player, long hostId, int rank, int badges) {
        Registration reg = new Registration();
        reg.setTournamentId(tournamentId);
        reg.setUserId(player.getId());
        reg.setOsuUserId(player.getOsuUserId());
        reg.setUsername(player.getUsername());
        reg.setRankValue(rank);
        reg.setBadgeCount(badges);
        reg.setBwsScore(BwsCalculator.calculate(rank, badges));
        reg.setStatus(RegistrationStatus.PENDING);
        reg.setCaptainVolunteer(false);
        reg.setPlayerNote("");
        registrationMapper.insert(reg);
        reg.setStatus(RegistrationStatus.APPROVED);
        reg.setReviewNote("演示数据：自动通过");
        reg.setReviewedByUserId(hostId);
        registrationMapper.review(reg, RegistrationStatus.PENDING);
        return reg;
    }

    private void seedBattleRoyaleCup(Map<Long, User> users, User host) {
        Tournament t = baseTournament("MP5 2026 暑期吃鸡赛", Ruleset.OSU, TournamentFormat.BATTLE_ROYALE, host);
        t.setDescription("""
                演示赛事：复刻 MP5 2026 暑期吃鸡赛规则（多房间分档、暗选图 + 固定/奖励 Mod 倍率、房主固定图与压轴图、2–15 缩圈表、2026 积分公式 (n-r)/(n-1)×100）。
                Room A 正在进行第 3 轮（包含未揭示暗选图），Room B 已完整打完 5 轮并决出冠军与抽奖权重。
                """.strip());
        t.setStartDate(LocalDate.of(2026, 7, 17));
        t.setMinRank(1);
        t.setMaxRank(200000);
        t.setStatus(TournamentStatus.BRACKET);
        tournamentMapper.insert(t);
        grantDemoStaff(t.getId(), users, host);

        battleRoyaleService.getOrCreateConfig(t.getId());

        // Create 14 players (8 for Room A, 6 for Room B)
        String[] names = {
                "KestrelBR", "MirageBR", "ValkyrieBR", "TempestBR", "NovaBR", "SolaceBR", "CobaltBR", "DriftBR",
                "EchoBR", "LumenBR", "SableBR", "OrionBR", "PulseBR", "ZephyrBR"
        };
        double[] pps = {5920, 5810, 5690, 5580, 5490, 5410, 5330, 5240, 5120, 4980, 4830, 4690, 4520, 4380};
        List<Entrant> entrants = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            User u = userService.ensureUser(8101L + i, names[i]);
            u.setPp(BigDecimal.valueOf(pps[i]));
            u.setGlobalRank(18000 + i * 1600);
            userMapper.updateProfile(u);
            Registration reg = seedApprovedSoloReg(t.getId(), u, host.getId(), 18000 + i * 1600, 0);
            Entrant e = new Entrant();
            e.setTournamentId(t.getId());
            e.setKind("PLAYER");
            e.setRegistrationId(reg.getId());
            e.setOsuUserId(u.getOsuUserId());
            e.setDisplayName(u.getUsername());
            e.setSeedValue(i + 1);
            e.setStatus("ACTIVE");
            entrantMapper.insert(e);
            entrants.add(e);
        }

        // -------- Room A (LIVE, R3/5, 8 players) --------
        BrRoom roomAEntity = battleRoyaleService.createRoomUnchecked(
                t.getId(),
                new BattleRoyaleService.RoomCreateCommand(
                        "A", "Room A · 巅峰缩圈", "5200–6000 PP",
                        LocalDateTime.of(2026, 7, 17, 20, 0),
                        "https://osu.ppy.sh/community/matches/990001",
                        true, false, "演示房间 A：第 3 轮进行中，未抽出的暗选图对公开视角隐藏。"));
        long roomA = roomAEntity.getId();
        for (int i = 0; i < 8; i++) {
            battleRoyaleService.addPlayerUnchecked(t, roomA,
                    new BattleRoyaleService.AddPlayerCommand(entrants.get(i).getId(), BigDecimal.valueOf(pps[i])));
        }
        // Host fixed maps for Room A (4 normal + 1 FINALE)
        String[][] hostMapsA = {
                {"410001", "Mili", "world.execute(me);", "Extra", "NM", "HD", "", "5.95", "212", "130", "9.2", "4.0", "false"},
                {"410002", "xi", "Blue Zenith", "Four Dimensions", "HT", "HR", "", "5.82", "248", "150", "8.6", "4.5", "false"},
                {"410003", "Camellia", "Exit This Earth's Atomosphere", "Evolution", "NM", "EZ", "", "5.90", "260", "178", "9.5", "4.0", "false"},
                {"410004", "DemoHost", "Aurora", "Extra", "NM", "HD", "", "5.80", "200", "155", "9.0", "4.0", "false"},
                {"410099", "Imperial Circus Dead Decadence", "Uta", "Himei", "NM", "HDHR", "", "6.35", "285", "195", "9.8", "4.2", "true"}
        };
        for (String[] hm : hostMapsA) {
            battleRoyaleService.addMapUnchecked(t, roomA, new BattleRoyaleService.MapInputCommand(
                    BrMapSource.HOST_FIXED, null, Long.parseLong(hm[0]), null, hm[1], hm[2], hm[3], "DemoHost",
                    new BigDecimal(hm[7]), Integer.parseInt(hm[8]), new BigDecimal(hm[9]),
                    new BigDecimal(hm[10]), new BigDecimal(hm[11]), hm[4], hm[5], hm[6],
                    Boolean.parseBoolean(hm[12]), true, ""));
        }
        // 8 Self-picks for Room A (hidden until drawn)
        String[][] selfPicksA = {
                {"420001", "YOASOBI", "Idol", "Insane", "NM", "HD"},
                {"420002", "UNDEAD CORPORATION", "Everything will freeze", "Hard", "DT", "NM"},
                {"420003", "Reol", "No title", "Lust", "NM", "HR"},
                {"420004", "t+pazolite", "Oshama Scramble!", "Party", "NM", "EZHD"},
                {"420005", "sakuzyo", "Altale", "Elegy", "NM", "HD"},
                {"420006", "Kenshi Yonezu", "Kick Back", "Chainsaw", "HT", "HDHR"},
                {"420007", "Aimer", "Zankyosanka", "Extra", "NM", "HD"},
                {"420008", "LeaF", "Mopemope", "Another", "NM", "EZ"}
        };
        for (int i = 0; i < 8; i++) {
            String[] sp = selfPicksA[i];
            battleRoyaleService.addMapUnchecked(t, roomA, new BattleRoyaleService.MapInputCommand(
                    BrMapSource.SELF_PICK, entrants.get(i).getId(), Long.parseLong(sp[0]), null,
                    sp[1], sp[2], sp[3], names[i], new BigDecimal("5.75"), 195, new BigDecimal("170"),
                    new BigDecimal("9.1"), new BigDecimal("4.0"), sp[4], sp[5], "", false, true, ""));
        }
        battleRoyaleService.startRoomUnchecked(t.getId(), roomA);
        Random rngA = new Random(20260717L);
        List<BrRoomMap> mapsA = brRoomMapMapper.findByRoom(roomA);
        Map<Long, BrRoomMap> mapAById = new HashMap<>();
        mapsA.forEach(m -> mapAById.put(m.getId(), m));

        // Play R1 (3 games) -> advance (8 -> 7)
        for (int g = 0; g < 3; g++) {
            BrRoomGame game = battleRoyaleService.drawNextMapUnchecked(t.getId(), roomA, null, rngA);
            BrRoomMap gm = mapAById.get(game.getMapId());
            List<BattleRoyaleService.ScoreEntryCommand> scores = new ArrayList<>();
            for (int p = 0; p < 8; p++) {
                long base = 820_000L - p * 48_000L + (g * 17_000L % 55_000L) - ((p + g) % 3) * 32_000L;
                String mods = switch ((p + g) % 5) {
                    case 0 -> "NF" + gm.getBonusMod();
                    case 1 -> "NFEZ";
                    case 2 -> "NFEZHD";
                    default -> "NF";
                };
                scores.add(new BattleRoyaleService.ScoreEntryCommand(entrants.get(p).getId(), Math.max(120_000L, base), mods, false, ""));
            }
            battleRoyaleService.saveGameScoresUnchecked(t.getId(), roomA, game.getId(),
                    new BattleRoyaleService.SaveScoresCommand(scores, false, ""));
        }
        battleRoyaleService.advanceRoundUnchecked(t.getId(), roomA);

        // Play R2 (3 games) -> advance (7 -> 5)
        BattleRoyaleService.RoomDetailView afterR1 = battleRoyaleService.roomDetailUnchecked(t.getId(), roomA);
        List<Long> aliveR2 = afterR1.standings().stream()
                .filter(p -> p.status() == BrPlayerStatus.ALIVE)
                .map(BattleRoyaleService.PlayerView::entrantId).toList();
        for (int g = 0; g < 3; g++) {
            BrRoomGame game = battleRoyaleService.drawNextMapUnchecked(t.getId(), roomA, null, rngA);
            BrRoomMap gm = mapAById.get(game.getMapId());
            List<BattleRoyaleService.ScoreEntryCommand> scores = new ArrayList<>();
            for (int p = 0; p < aliveR2.size(); p++) {
                long base = 860_000L - p * 52_000L + ((p * 23_000L + g * 41_000L) % 60_000L);
                String mods = p == 1 ? "NF" + gm.getBonusMod() : (p == 3 ? "NFEZ" : "NF");
                scores.add(new BattleRoyaleService.ScoreEntryCommand(aliveR2.get(p), Math.max(150_000L, base), mods, false, ""));
            }
            battleRoyaleService.saveGameScoresUnchecked(t.getId(), roomA, game.getId(),
                    new BattleRoyaleService.SaveScoresCommand(scores, false, ""));
        }
        battleRoyaleService.advanceRoundUnchecked(t.getId(), roomA);

        // R3: draw & score game 1, then draw game 2 (PENDING live!)
        BattleRoyaleService.RoomDetailView afterR2 = battleRoyaleService.roomDetailUnchecked(t.getId(), roomA);
        List<Long> aliveR3 = afterR2.standings().stream()
                .filter(p -> p.status() == BrPlayerStatus.ALIVE)
                .map(BattleRoyaleService.PlayerView::entrantId).toList();
        BrRoomGame r3g1 = battleRoyaleService.drawNextMapUnchecked(t.getId(), roomA, null, rngA);
        BrRoomMap r3g1Map = mapAById.get(r3g1.getMapId());
        List<BattleRoyaleService.ScoreEntryCommand> r3Scores = new ArrayList<>();
        for (int p = 0; p < aliveR3.size(); p++) {
            long base = 880_000L - p * 49_000L;
            String mods = p == 0 ? "NF" + (r3g1Map.getBonusMod().equals("NM") ? "HD" : r3g1Map.getBonusMod()) : "NF";
            r3Scores.add(new BattleRoyaleService.ScoreEntryCommand(aliveR3.get(p), base, mods, false, ""));
        }
        battleRoyaleService.saveGameScoresUnchecked(t.getId(), roomA, r3g1.getId(),
                new BattleRoyaleService.SaveScoresCommand(r3Scores, false, ""));
        battleRoyaleService.drawNextMapUnchecked(t.getId(), roomA, null, rngA);

        // -------- Room B (COMPLETED, 6 players, 5 rounds, 11 games, FINALE last) --------
        BrRoom roomBEntity = battleRoyaleService.createRoomUnchecked(
                t.getId(),
                new BattleRoyaleService.RoomCreateCommand(
                        "B", "Room B · 挑战缩圈", "4200–5200 PP",
                        LocalDateTime.of(2026, 7, 18, 20, 0),
                        "https://osu.ppy.sh/community/matches/990002",
                        true, false, "演示房间 B：已完成 5 轮缩圈与压轴决赛图，展示冠军与 Supporter 抽奖权重。"));
        long roomB = roomBEntity.getId();
        for (int i = 8; i < 14; i++) {
            battleRoyaleService.addPlayerUnchecked(t, roomB,
                    new BattleRoyaleService.AddPlayerCommand(entrants.get(i).getId(), BigDecimal.valueOf(pps[i])));
        }
        for (int i = 0; i < 5; i++) {
            boolean isFinale = i == 4;
            battleRoyaleService.addMapUnchecked(t, roomB, new BattleRoyaleService.MapInputCommand(
                    BrMapSource.HOST_FIXED, null, 430001L + i, null,
                    "MP5 Host", isFinale ? "Grand Finale Anthem" : "Fixed Arena #" + (i + 1),
                    isFinale ? "Finale" : "Extra", "DemoHost",
                    new BigDecimal(isFinale ? "6.10" : "5.55"), 205, new BigDecimal("176"),
                    new BigDecimal("9.2"), new BigDecimal("4.0"), "NM", isFinale ? "HDHR" : "HD", "",
                    isFinale, true, ""));
        }
        for (int i = 0; i < 6; i++) {
            battleRoyaleService.addMapUnchecked(t, roomB, new BattleRoyaleService.MapInputCommand(
                    BrMapSource.SELF_PICK, entrants.get(8 + i).getId(), 440001L + i, null,
                    names[8 + i], "Secret Pick #" + (i + 1), "Insane", names[8 + i],
                    new BigDecimal("5.45"), 185, new BigDecimal("162"),
                    new BigDecimal("9.0"), new BigDecimal("4.0"), "NM", i % 2 == 0 ? "HD" : "EZ", "",
                    false, true, ""));
        }
        battleRoyaleService.startRoomUnchecked(t.getId(), roomB);
        Random rngB = new Random(20260718L);
        List<BrShrinkFlowTable.RoundPlan> planB = BrShrinkFlowTable.plan(BrFlowPreset.SUMMER_2026, 6);
        for (BrShrinkFlowTable.RoundPlan rp : planB) {
            BattleRoyaleService.RoomDetailView snap = battleRoyaleService.roomDetailUnchecked(t.getId(), roomB);
            List<Long> aliveIds = snap.standings().stream()
                    .filter(p -> p.status() == BrPlayerStatus.ALIVE)
                    .map(BattleRoyaleService.PlayerView::entrantId).toList();
            for (int g = 0; g < rp.gamesCount(); g++) {
                BrRoomGame game = battleRoyaleService.drawNextMapUnchecked(t.getId(), roomB, null, rngB);
                List<BattleRoyaleService.ScoreEntryCommand> scores = new ArrayList<>();
                for (int p = 0; p < aliveIds.size(); p++) {
                    long base = 910_000L - p * 60_000L + ((rp.roundNumber() * 19_000L + g * 27_000L + p * 11_000L) % 45_000L);
                    String mods = p == 0 ? "NFHD" : (p == aliveIds.size() - 1 ? "NFEZ" : "NF");
                    scores.add(new BattleRoyaleService.ScoreEntryCommand(aliveIds.get(p), Math.max(120_000L, base), mods, false, ""));
                }
                battleRoyaleService.saveGameScoresUnchecked(t.getId(), roomB, game.getId(),
                        new BattleRoyaleService.SaveScoresCommand(scores, false, ""));
            }
            battleRoyaleService.advanceRoundUnchecked(t.getId(), roomB);
        }
    }

    private void seedIcpcMarathon(Map<Long, User> users, User host,
                                  Map<Long, OsuModels.BeatmapInfo> liveIcpcMaps) {
        Tournament t = baseTournament("ICPC osu! 3h Marathon 2026", Ruleset.OSU, TournamentFormat.ICPC, host);
        t.setDescription("""
                ACM-ICPC 风格三人一房 3 小时图池马拉松（16 支队伍，A–M 共 13 张真实谱面，4.38★–8.35★ 乱序难度，含 Ranked / Loved）。
                同时仅允许 1 名队员上机；单图 ≥50w 过图、2 名不同队员过图即 AC、<40w 记 15 分钟罚时（40w–50w 安全区免罚时）。
                当前处于最后 1 小时封榜阶段：公开榜单会遮蔽封榜后的提交为 ?，裁判/管理员可通过 includeFrozen=true 查看真实榜单。
                """.strip());
        t.setStartDate(LocalDate.now());
        t.setTeamMinSize(3);
        t.setTeamMaxSize(3);
        t.setStatus(TournamentStatus.BRACKET);
        tournamentMapper.insert(t);
        grantDemoStaff(t.getId(), users, host);

        String[][] teamDefs = {
                {"Accepted!", "AC"},
                {"Runtime Error", "RTE"},
                {"O(n log n) Gang", "NLGN"},
                {"Stream Overdrive", "SO"},
                {"Zero Miss Theory", "ZMT"},
                {"Sliderbreak Club", "SBC"},
                {"Memory Limit", "MLE"},
                {"Time Limit Exceeded", "TLE"},
                {"Hidden Enjoyers", "HD"},
                {"EZ Reading Lab", "EZL"},
                {"Choke Artists", "CHK"},
                {"Wrong Answer", "WA"},
                {"Notelock Survivors", "NLS"},
                {"PP Farmers United", "PPF"},
                {"Warmup Forever", "WF"},
                {"Compilation Error", "CE"}
        };
        List<Entrant> entrants = new ArrayList<>();
        List<List<User>> rosters = new ArrayList<>();
        long nextOsuId = 5101L;
        for (int i = 0; i < teamDefs.length; i++) {
            List<User> members = new ArrayList<>();
            for (int m = 0; m < 3; m++) {
                long osuId = nextOsuId++;
                String uname = teamDefs[i][1] + "_P" + (m + 1);
                User u = userService.ensureUser(osuId, uname);
                if (u.getGlobalRank() == null) {
                    u.setGlobalRank(800 + i * 550 + m * 220);
                    u.setCountryCode(switch ((i + m) % 5) {
                        case 0 -> "CN";
                        case 1 -> "JP";
                        case 2 -> "TW";
                        case 3 -> "KR";
                        default -> "SG";
                    });
                    u.setPp(BigDecimal.valueOf(Math.max(2400, 9600 - i * 380 - m * 140)));
                    userMapper.updateProfile(u);
                }
                members.add(u);
            }
            Team tm = team(t.getId(), teamDefs[i][0], teamDefs[i][1], members.get(0), TeamStatus.APPROVED);
            for (int m = 0; m < 3; m++) {
                addMember(tm, members.get(m),
                        m == 0 ? TeamMemberRole.CAPTAIN : TeamMemberRole.MEMBER,
                        TeamMemberStatus.ACTIVE, members.get(0));
            }
            Entrant e = new Entrant();
            e.setTournamentId(t.getId());
            e.setKind("TEAM");
            e.setTeamId(tm.getId());
            e.setDisplayName(tm.getName());
            e.setSeedValue(i + 1);
            e.setStatus("ACTIVE");
            entrantMapper.insert(e);
            entrants.add(e);
            rosters.add(members);
        }

        // Start 140 minutes ago with 180 min duration and 60 min freeze -> currently 20 min inside freeze window!
        LocalDateTime start = LocalDateTime.now().minusMinutes(140).withSecond(0).withNano(0);
        IcpcConfig cfg = new IcpcConfig();
        cfg.setTournamentId(t.getId());
        cfg.setStatus(IcpcStatus.SETUP);
        cfg.setContestStartAt(start);
        cfg.setContestEndAt(start.plusMinutes(180));
        cfg.setDurationMinutes(180);
        cfg.setSolversRequired(2);
        cfg.setPassScoreThreshold(500_000L);
        cfg.setPenaltyScoreThreshold(400_000L);
        cfg.setWrongAttemptPenaltyMinutes(15);
        cfg.setMaxSimultaneousPlayers(1);
        cfg.setFreezeMinutesBeforeEnd(60);
        cfg.setProblemsPublished(true);
        cfg.setScoreboardUnfrozen(false);
        cfg.setNotes("20:00–23:00 三小时冲刺，最后 60 分钟封榜");
        icpcConfigMapper.insert(cfg);

        // 13 real osu!standard beatmaps A-M in shuffled difficulty order (4.38★ - 8.35★).
        // Prefer live metadata fetched outside the DB transaction when osu! API v2 is configured.
        List<IcpcProblem> problems = new ArrayList<>();
        for (int i = 0; i < ICPC_REAL_MAPS.length; i++) {
            String[] m = ICPC_REAL_MAPS[i];
            long beatmapId = Long.parseLong(m[1]);
            Long fallbackSetId = m[2].isEmpty() ? null : Long.parseLong(m[2]);
            OsuModels.BeatmapInfo live = liveIcpcMaps.get(beatmapId);
            String artist = live != null && !live.artist().isBlank() ? live.artist() : m[3];
            String title = live != null && !live.title().isBlank() ? live.title() : m[4];
            String version = live != null && !live.version().isBlank() ? live.version() : m[5];
            String mapper = live != null && !live.mapper().isBlank() ? live.mapper() : m[6];
            BigDecimal starRating = live != null && live.starRating() != null ? live.starRating() : new BigDecimal(m[7]);
            Long setId = live != null && live.beatmapsetId() > 0 ? Long.valueOf(live.beatmapsetId()) : fallbackSetId;
            Integer totalLength = live != null && live.totalLength() != null ? live.totalLength() : 195 + (i * 19) % 140;
            BigDecimal bpm = live != null && live.bpm() != null ? live.bpm() : new BigDecimal(158 + (i * 13) % 72);
            String mapStatus = live != null && live.status() != null && !live.status().isBlank()
                    ? live.status().toUpperCase(Locale.ROOT)
                    : m[9];
            problems.add(icpcService.addProblemUnchecked(t.getId(), new IcpcService.ProblemInputCommand(
                    m[0], i + 1, null, beatmapId, setId,
                    artist, title, version, mapper,
                    starRating, totalLength, bpm,
                    m[8], mapStatus, "")));
        }

        icpcService.startUnchecked(t.getId(), start);
        for (int i = 0; i < entrants.size(); i++) {
            icpcService.bindRoomUnchecked(t.getId(), entrants.get(i).getId(),
                    "https://osu.ppy.sh/community/matches/" + (190001001L + i));
        }

        // Deterministic attempt generator correlated with star rating (NOT letter order!).
        // Easy sign-ins: H (4.38★), I (4.62★), D (4.75★)
        // Mid tier:      B (5.42★), C (5.75★), L (5.95★), M (6.24★), F (6.80★), G (7.04★)
        // Hard / boss:   J (7.57★), E (7.67★), A (8.04★), K (8.35★ - unsolved pre-freeze!)
        Random rng = new Random(20261231L);
        int[] solveOrderByStar = {7, 8, 3, 1, 2, 11, 12, 5, 6, 9, 4, 0, 10};
        int[] targetPreFreezeSolves = {14, 13, 12, 10, 9, 8, 7, 6, 4, 3, 2, 1, 0};
        int[] firstBloodCandidates = {0, 1, 2, 3, 4, 5, 0, 1, 2, 0, 1, 3, -1};

        record SeedSpec(int teamIdx, int probIdx, int playerIdx, long score, int minute, int simul, String mods) {
        }
        List<SeedSpec> specs = new ArrayList<>();

        for (int rank = 0; rank < solveOrderByStar.length; rank++) {
            int pIdx = solveOrderByStar[rank];
            String mod = ICPC_REAL_MAPS[pIdx][8];
            int solveCount = targetPreFreezeSolves[rank];
            int fbTeam = firstBloodCandidates[rank];

            // Build ordered team indices who solve before freeze (skill-weighted with variety).
            List<Integer> solvers = new ArrayList<>();
            if (fbTeam >= 0 && solveCount > 0) {
                solvers.add(fbTeam);
            }
            for (int ti = 0; ti < entrants.size() && solvers.size() < solveCount; ti++) {
                if (!solvers.contains(ti)) {
                    // Slight shuffle so lower-seeded teams occasionally snatch earlier solves on gimmick/EZ/HD maps.
                    boolean skip = (rank >= 4 && rank <= 7 && ti < 3 && rng.nextInt(5) == 0);
                    if (!skip) solvers.add(ti);
                }
            }
            for (int ti = 0; ti < entrants.size() && solvers.size() < solveCount; ti++) {
                if (!solvers.contains(ti)) solvers.add(ti);
            }

            int baseStart = 8 + rank * 6;
            for (int sIdx = 0; sIdx < solvers.size(); sIdx++) {
                int ti = solvers.get(sIdx);
                int solveMin = Math.min(118, baseStart + sIdx * 4 + rng.nextInt(7) + (ti == fbTeam ? 0 : 3));
                int firstPassMin = Math.max(4, solveMin - 4 - rng.nextInt(7));

                // Occasional failed attempt (<400k -> +15m) or safe near-miss (400k-499k -> 0m) before solve.
                int failRoll = rng.nextInt(10);
                if (failRoll < 3) {
                    int tries = (failRoll == 0 && rank >= 4) ? 2 : 1;
                    for (int k = 0; k < tries; k++) {
                        int fm = Math.max(2, firstPassMin - 3 - (tries - k) * 3);
                        specs.add(new SeedSpec(ti, pIdx, (ti + k) % 3, 240_000L + rng.nextInt(145_000), fm, 1, mod));
                    }
                } else if (failRoll < 6) {
                    int nm = Math.max(3, firstPassMin - 2);
                    specs.add(new SeedSpec(ti, pIdx, (ti + 1) % 3, 405_000L + rng.nextInt(90_000), nm, 1, mod));
                }

                // 2 distinct players pass -> AC.
                int pA = ti % 3;
                int pB = (ti + 1) % 3;
                specs.add(new SeedSpec(ti, pIdx, pA, 510_000L + rng.nextInt(320_000), firstPassMin, 1, mod));
                specs.add(new SeedSpec(ti, pIdx, pB, 505_000L + rng.nextInt(310_000), solveMin, 1, mod));
            }

            // Add partial (1/2) and failed/near-miss attempts for non-solving teams near the frontier.
            int extraCount = Math.min(4, entrants.size() - solvers.size());
            int added = 0;
            for (int ti = 0; ti < entrants.size() && added < extraCount; ti++) {
                if (solvers.contains(ti)) continue;
                added++;
                int m = Math.min(117, baseStart + 18 + rng.nextInt(35));
                if (pIdx != 10 && added <= 2 && rank <= 9) {
                    // Partial 1/2 progress
                    specs.add(new SeedSpec(ti, pIdx, ti % 3, 508_000L + rng.nextInt(140_000), m, 1, mod));
                } else if (added % 2 == 0) {
                    // Safe near-miss (400k-499k)
                    specs.add(new SeedSpec(ti, pIdx, (ti + 1) % 3, 412_000L + rng.nextInt(84_000), m, 1, mod));
                } else {
                    // Failed attempt (<400k)
                    int tries = (pIdx == 10 || rank >= 8) ? 2 : 1;
                    for (int k = 0; k < tries; k++) {
                        specs.add(new SeedSpec(ti, pIdx, (ti + k) % 3, 180_000L + rng.nextInt(195_000),
                                Math.max(15, m - k * 5), 1, mod));
                    }
                }
            }
        }

        // Add 3 multi-player violations (ignored by scoring, surfaced in Staff Jury violation queue).
        specs.add(new SeedSpec(1, 5, 0, 615_000L, 64, 2, "EZ"));
        specs.add(new SeedSpec(4, 2, 1, 588_000L, 88, 2, "FM"));
        specs.add(new SeedSpec(9, 12, 2, 542_000L, 101, 3, "HR"));

        // Add rich frozen-window attempts (122m - 138m) so unfreezing visibly shakes up the scoreboard!
        // Include a dramatic frozen solve attempt on boss map K (10) at 138m (latest attempt is always masked).
        specs.add(new SeedSpec(0, 9, 0, 540_000L, 122, 1, "FM"));
        specs.add(new SeedSpec(0, 9, 1, 528_000L, 127, 1, "FM"));
        specs.add(new SeedSpec(1, 6, 0, 565_000L, 123, 1, "NM"));
        specs.add(new SeedSpec(1, 6, 2, 530_000L, 129, 1, "NM"));
        specs.add(new SeedSpec(2, 0, 0, 550_000L, 124, 1, "HR"));
        specs.add(new SeedSpec(2, 0, 1, 512_000L, 131, 1, "HR"));
        specs.add(new SeedSpec(3, 2, 2, 475_000L, 126, 1, "FM"));
        specs.add(new SeedSpec(4, 6, 0, 355_000L, 128, 1, "NM"));
        specs.add(new SeedSpec(5, 12, 1, 535_000L, 130, 1, "HR"));
        specs.add(new SeedSpec(6, 5, 2, 522_000L, 132, 1, "EZ"));
        specs.add(new SeedSpec(7, 11, 0, 545_000L, 133, 1, "DT"));
        specs.add(new SeedSpec(8, 1, 1, 538_000L, 134, 1, "HD"));
        specs.add(new SeedSpec(10, 7, 2, 488_000L, 135, 1, "HD"));
        specs.add(new SeedSpec(12, 8, 0, 518_000L, 136, 1, "NM"));
        specs.add(new SeedSpec(13, 3, 1, 526_000L, 137, 1, "NM"));
        specs.add(new SeedSpec(0, 10, 2, 492_000L, 138, 1, "NM"));

        specs.sort(Comparator.comparingInt(SeedSpec::minute)
                .thenComparingInt(SeedSpec::teamIdx)
                .thenComparingInt(SeedSpec::probIdx));
        for (SeedSpec s : specs) {
            seedAttempt(t.getId(), entrants.get(s.teamIdx()), problems.get(s.probIdx()),
                    rosters.get(s.teamIdx()).get(s.playerIdx()), s.score(),
                    start.plusMinutes(s.minute()), s.simul(), s.mods());
        }
    }

    private void seedAttempt(long tournamentId, Entrant entrant, IcpcProblem problem, User player,
                             long score, LocalDateTime attemptedAt, int simulCount, String mods) {
        icpcService.recordAttemptUnchecked(tournamentId, new IcpcService.RecordAttemptCommand(
                entrant.getId(), problem.getId(), player.getOsuUserId(),
                score, new BigDecimal("96.50"), 840, mods, true, attemptedAt, simulCount, ""));
    }

    private void seedArchivedEvent(User host) {
        Tournament t = baseTournament("Autumn Taiko Sprint 2025", Ruleset.TAIKO, TournamentFormat.SOLO_1V1, host);
        t.setDescription("历史归档赛事示例：归档后仅可只读查看。");
        t.setStartDate(LocalDate.of(2025, 10, 4));
        t.setStatus(TournamentStatus.ARCHIVED);
        tournamentMapper.insert(t);
        TournamentStaffRole role = new TournamentStaffRole();
        role.setTournamentId(t.getId());
        role.setUserId(host.getId());
        role.setRoleName(StaffRole.HOST);
        role.setAssignedByUserId(host.getId());
        staffRoleMapper.insert(role);
    }

    private Tournament baseTournament(String name, Ruleset ruleset, TournamentFormat format, User host) {
        Tournament t = new Tournament();
        t.setName(name);
        t.setRuleset(ruleset);
        t.setFormat(format);
        t.setDescription("");
        t.setSeedingMethod(SeedingMethod.Z_SCORE);
        t.setPrelimFormat(PrelimFormat.NONE);
        t.setBracketType(BracketType.SINGLE_ELIMINATION);
        t.setGrandFinalResetEnabled(true);
        t.setCoachEnabled(false);
        t.setCreatorUserId(host.getId());
        return t;
    }

    private void grantDemoStaff(long tournamentId, Map<Long, User> users, User host) {
        for (DevAccountCatalog.Account account : DevAccountCatalog.ACCOUNTS) {
            if (account.staffRole() == null) {
                continue;
            }
            TournamentStaffRole role = new TournamentStaffRole();
            role.setTournamentId(tournamentId);
            role.setUserId(users.get(account.osuUserId()).getId());
            role.setRoleName(account.staffRole());
            role.setAssignedByUserId(host.getId());
            staffRoleMapper.insert(role);
        }
    }

    private Stage createStage(long tournamentId, String name, StageType type, int sortOrder) {
        Stage stage = new Stage();
        stage.setTournamentId(tournamentId);
        stage.setName(name);
        stage.setType(type);
        stage.setSortOrder(sortOrder);
        stageMapper.insert(stage);
        return stage;
    }

    private Mappool createPool(Stage stage, String name, boolean published) {
        Mappool pool = new Mappool();
        pool.setStageId(stage.getId());
        pool.setName(name);
        pool.setDescription("");
        pool.setPublished(published);
        mappoolMapper.insert(pool);
        if (published) {
            pool.setPublishedAt(LocalDateTime.now());
            mappoolMapper.updatePublished(pool);
        }
        return pool;
    }

    private MappoolSlot slot(Mappool pool, SlotCategory category, int order, long beatmapId, String artist, String title,
                             String version, String mapper, String stars, int length, String bpm) {
        MappoolSlot slot = new MappoolSlot();
        slot.setMappoolId(pool.getId());
        slot.setCategory(category);
        slot.setOrderIndex(order);
        slot.setLabel(category == SlotCategory.TB ? "TB" : category.name() + order);
        slot.setBeatmapId(beatmapId);
        slot.setBeatmapsetId(beatmapId - 100000L);
        slot.setArtist(artist);
        slot.setTitle(title);
        slot.setVersion(version);
        slot.setMapper(mapper);
        slot.setStarRating(new BigDecimal(stars));
        slot.setMode("osu");
        slot.setTotalLength(length);
        slot.setBpm(new BigDecimal(bpm));
        slot.setCustomNote("");
        slotMapper.insert(slot);
        return slot;
    }

    private Team team(long tournamentId, String name, String tag, User captain, TeamStatus status) {
        Team team = new Team();
        team.setTournamentId(tournamentId);
        team.setName(name);
        team.setNameKey(name.toLowerCase(Locale.ROOT));
        team.setTag(tag);
        team.setDescription("演示队伍");
        team.setCaptainUserId(captain.getId());
        team.setStatus(status);
        teamMapper.insert(team);
        return team;
    }

    private void addMember(Team team, User user, TeamMemberRole role, TeamMemberStatus status, User invitedBy) {
        TeamMember member = new TeamMember();
        member.setTeamId(team.getId());
        member.setUserId(user.getId());
        member.setOsuUserId(user.getOsuUserId());
        member.setUsername(user.getUsername());
        Integer rank = PLAYER_RANKS.get(user.getOsuUserId());
        member.setRankValue(rank);
        member.setBadgeCount(0);
        member.setBwsScore(rank == null ? null : BwsCalculator.calculate(rank, 0));
        member.setMemberRole(role);
        member.setStatus(status);
        member.setInvitedByUserId(invitedBy == null ? null : invitedBy.getId());
        memberMapper.insert(member);
    }
}
