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

    private static final Map<Long, Integer> PLAYER_RANKS = Map.ofEntries(
            Map.entry(2001L, 1180), Map.entry(2002L, 2450), Map.entry(2003L, 3320), Map.entry(2004L, 4105),
            Map.entry(2005L, 5210), Map.entry(2006L, 6730), Map.entry(2007L, 8020), Map.entry(2008L, 9540),
            Map.entry(3001L, 420), Map.entry(3002L, 890), Map.entry(3003L, 1560));

    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        if (!properties.getDev().isSeedDemo()) {
            return;
        }
        try {
            tx.executeWithoutResult(status -> seedInternal());
        } catch (RuntimeException ex) {
            log.warn("Dev demo seeding failed: {}", ex.getMessage(), ex);
        }
    }

    private void seedInternal() {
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
            registrationMapper.review(reg);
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

        tournamentMapper.updateStatus(t.getId(), TournamentStatus.BRACKET.name());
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
            registrationMapper.review(reg);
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
            registrationMapper.review(reg);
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
        t.setBracketType(BracketType.SINGLE_ELIMINATION);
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
