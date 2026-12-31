package com.tourneymanager;

import com.tourneymanager.coach.*;
import com.tourneymanager.draft.*;
import com.tourneymanager.mappool.*;
import com.tourneymanager.registration.BwsCalculator;
import com.tourneymanager.registration.Registration;
import com.tourneymanager.registration.RegistrationMapper;
import com.tourneymanager.registration.RegistrationStatus;
import com.tourneymanager.support.ApiTestBase;
import com.tourneymanager.team.*;
import com.tourneymanager.tournament.*;
import com.tourneymanager.user.User;
import com.tourneymanager.user.UserMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Flyway migration + MyBatis mapper persistence, including database-level constraints. */
class MigrationAndMapperTest extends ApiTestBase {
    @Autowired Flyway flyway;
    @Autowired UserMapper userMapper;
    @Autowired TournamentMapper tournamentMapper;
    @Autowired RegistrationMapper registrationMapper;
    @Autowired StageMapper stageMapper;
    @Autowired MappoolMapper mappoolMapper;
    @Autowired MappoolSlotMapper slotMapper;
    @Autowired TeamMapper teamMapper;
    @Autowired DraftSessionMapper draftSessionMapper;
    @Autowired DraftCaptainMapper draftCaptainMapper;
    @Autowired DraftPickMapper draftPickMapper;
    @Autowired CoachRegistrationMapper coachRegistrationMapper;
    @Autowired TeamCoachProposalMapper teamCoachProposalMapper;

    @Test
    void flywayAppliedAllMigrations() {
        assertThat(flyway.info().current()).isNotNull();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("10");
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void icpcConstraintsAllowTs1ForIcpcAndRejectNonIcpcSinglePlayerTeams() {
        User creator = userService.ensureUser(5099L, "IcpcHost");
        Tournament icpc = new Tournament();
        icpc.setName("ICPC TS1");
        icpc.setRuleset(Ruleset.OSU);
        icpc.setFormat(TournamentFormat.ICPC);
        icpc.setStatus(TournamentStatus.DRAFT);
        icpc.setDescription("");
        icpc.setTeamMinSize(1);
        icpc.setTeamMaxSize(1);
        icpc.setSeedingMethod(SeedingMethod.Z_SCORE);
        icpc.setBracketType(BracketType.SINGLE_ELIMINATION);
        icpc.setCreatorUserId(creator.getId());
        tournamentMapper.insert(icpc);
        assertThat(tournamentMapper.findById(icpc.getId()).orElseThrow().getFormat()).isEqualTo(TournamentFormat.ICPC);

        Tournament premade = new Tournament();
        premade.setName("Bad TS1 Premade");
        premade.setRuleset(Ruleset.OSU);
        premade.setFormat(TournamentFormat.TEAM_PREMADE);
        premade.setStatus(TournamentStatus.DRAFT);
        premade.setDescription("");
        premade.setTeamMinSize(1);
        premade.setTeamMaxSize(3);
        premade.setSeedingMethod(SeedingMethod.Z_SCORE);
        premade.setBracketType(BracketType.SINGLE_ELIMINATION);
        premade.setCreatorUserId(creator.getId());
        assertThatThrownBy(() -> tournamentMapper.insert(premade))
                .isInstanceOf(DataAccessException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).containsIgnoringCase("ck_tournaments_team_size"));
    }

    @Test
    void userMapperRoundTripsAndEnforcesUniqueOsuId() {
        User user = new User();
        user.setOsuUserId(424242L);
        user.setUsername("Mapper Test");
        user.setPp(new BigDecimal("1234.50"));
        user.setGlobalRank(9876);
        userMapper.insert(user);
        assertThat(user.getId()).isNotNull();
        User loaded = userMapper.findByOsuUserId(424242L).orElseThrow();
        assertThat(loaded.getUsername()).isEqualTo("Mapper Test");
        assertThat(loaded.getPp()).isEqualByComparingTo("1234.50");
        assertThat(loaded.getCreatedAt()).isNotNull();

        User duplicate = new User();
        duplicate.setOsuUserId(424242L);
        duplicate.setUsername("Duplicate");
        assertThatThrownBy(() -> userMapper.insert(duplicate)).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void tournamentMapperPersistsEnumsAndCheckConstraintsRejectBadRanges() {
        User creator = userService.ensureUser(5001L, "Creator");
        Tournament t = new Tournament();
        t.setName("Mapper Cup");
        t.setRuleset(Ruleset.MANIA);
        t.setFormat(TournamentFormat.TEAM_PREMADE);
        t.setStatus(TournamentStatus.DRAFT);
        t.setDescription("");
        t.setTeamMinSize(2);
        t.setTeamMaxSize(4);
        t.setSeedingMethod(SeedingMethod.AVG_RANK);
        t.setBracketType(BracketType.DOUBLE_ELIMINATION);
        t.setCreatorUserId(creator.getId());
        tournamentMapper.insert(t);
        Tournament loaded = tournamentMapper.findById(t.getId()).orElseThrow();
        assertThat(loaded.getRuleset()).isEqualTo(Ruleset.MANIA);
        assertThat(loaded.getFormat()).isEqualTo(TournamentFormat.TEAM_PREMADE);
        assertThat(loaded.getSeedingMethod()).isEqualTo(SeedingMethod.AVG_RANK);
        assertThat(loaded.getBracketType()).isEqualTo(BracketType.DOUBLE_ELIMINATION);

        Tournament bad = new Tournament();
        bad.setName("Bad Range");
        bad.setRuleset(Ruleset.OSU);
        bad.setFormat(TournamentFormat.SOLO_1V1);
        bad.setStatus(TournamentStatus.DRAFT);
        bad.setDescription("");
        bad.setMinRank(5000);
        bad.setMaxRank(100);
        bad.setSeedingMethod(SeedingMethod.Z_SCORE);
        bad.setBracketType(BracketType.SINGLE_ELIMINATION);
        bad.setCreatorUserId(creator.getId());
        assertThatThrownBy(() -> tournamentMapper.insert(bad))
                .isInstanceOf(DataAccessException.class)
                .hasRootCauseInstanceOf(SQLException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).containsIgnoringCase("ck_tournaments_rank_range"));
    }

    @Test
    void registrationUniquePerTournamentAndOsuUser() {
        User creator = userService.ensureUser(5002L, "Host");
        User player = userService.ensureUser(5003L, "Player");
        Tournament t = new Tournament();
        t.setName("Reg Cup");
        t.setRuleset(Ruleset.OSU);
        t.setFormat(TournamentFormat.SOLO_1V1);
        t.setStatus(TournamentStatus.REGISTRATION);
        t.setDescription("");
        t.setSeedingMethod(SeedingMethod.Z_SCORE);
        t.setBracketType(BracketType.SINGLE_ELIMINATION);
        t.setCreatorUserId(creator.getId());
        tournamentMapper.insert(t);
        Registration reg = registration(t.getId(), player);
        registrationMapper.insert(reg);
        assertThat(registrationMapper.findById(reg.getId()).orElseThrow().getStatus()).isEqualTo(RegistrationStatus.PENDING);
        assertThatThrownBy(() -> registrationMapper.insert(registration(t.getId(), player)))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void mappoolSlotLabelsAreUniqueAndCategoryCheckedByDatabase() {
        User creator = userService.ensureUser(5004L, "Pooler");
        Tournament t = new Tournament();
        t.setName("Pool Cup");
        t.setRuleset(Ruleset.OSU);
        t.setFormat(TournamentFormat.SOLO_1V1);
        t.setStatus(TournamentStatus.DRAFT);
        t.setDescription("");
        t.setSeedingMethod(SeedingMethod.Z_SCORE);
        t.setBracketType(BracketType.SINGLE_ELIMINATION);
        t.setCreatorUserId(creator.getId());
        tournamentMapper.insert(t);
        Stage stage = new Stage();
        stage.setTournamentId(t.getId());
        stage.setName("Qualifiers");
        stage.setType(StageType.QUALIFIERS);
        stage.setSortOrder(1);
        stageMapper.insert(stage);
        Mappool pool = new Mappool();
        pool.setStageId(stage.getId());
        pool.setName("Q Pool");
        pool.setDescription("");
        pool.setPublished(false);
        mappoolMapper.insert(pool);
        slotMapper.insert(slot(pool.getId(), SlotCategory.NM, 1));
        assertThat(slotMapper.findByMappoolAndLabel(pool.getId(), "NM1")).isPresent();
        assertThatThrownBy(() -> slotMapper.insert(slot(pool.getId(), SlotCategory.NM, 1)))
                .isInstanceOf(DuplicateKeyException.class);
        // Deleting the stage cascades to the pool and its slots.
        stageMapper.delete(stage.getId());
        assertThat(mappoolMapper.findById(pool.getId())).isEmpty();
        assertThat(slotMapper.findByMappoolId(pool.getId())).isEmpty();
    }

    @Test
    void draftTablesPersistAndEnforceConstraints() {
        User host = userService.ensureUser(5010L, "DraftHost");
        User cap = userService.ensureUser(5011L, "DraftCap");
        User pickUser = userService.ensureUser(5012L, "DraftPick");
        Tournament t = new Tournament();
        t.setName("Draft Mapper Cup");
        t.setRuleset(Ruleset.OSU);
        t.setFormat(TournamentFormat.TEAM_DRAFT);
        t.setDraftTiming(DraftTiming.AFTER_QUALIFIERS);
        t.setStatus(TournamentStatus.QUALIFIERS);
        t.setDescription("");
        t.setTeamMinSize(2);
        t.setTeamMaxSize(3);
        t.setSeedingMethod(SeedingMethod.Z_SCORE);
        t.setBracketType(BracketType.SINGLE_ELIMINATION);
        t.setCreatorUserId(host.getId());
        tournamentMapper.insert(t);
        Tournament loaded = tournamentMapper.findById(t.getId()).orElseThrow();
        assertThat(loaded.getFormat()).isEqualTo(TournamentFormat.TEAM_DRAFT);
        assertThat(loaded.getDraftTiming()).isEqualTo(DraftTiming.AFTER_QUALIFIERS);

        Registration capReg = registration(t.getId(), cap);
        capReg.setCaptainVolunteer(true);
        registrationMapper.insert(capReg);
        assertThat(registrationMapper.findById(capReg.getId()).orElseThrow().getCaptainVolunteer()).isTrue();
        Registration pickReg = registration(t.getId(), pickUser);
        registrationMapper.insert(pickReg);

        Team team = new Team();
        team.setTournamentId(t.getId());
        team.setName("Alpha");
        team.setNameKey("alpha");
        team.setDescription("");
        team.setCaptainUserId(cap.getId());
        team.setStatus(TeamStatus.DRAFT);
        teamMapper.insert(team);

        DraftSession session = new DraftSession();
        session.setTournamentId(t.getId());
        session.setStatus(DraftStatus.LIVE);
        session.setRosterSize(2);
        session.setCurrentPickNumber(1);
        draftSessionMapper.insert(session);
        assertThat(draftSessionMapper.findByTournamentId(t.getId())).isPresent();

        DraftCaptain captain = new DraftCaptain();
        captain.setSessionId(session.getId());
        captain.setTournamentId(t.getId());
        captain.setTeamId(team.getId());
        captain.setRegistrationId(capReg.getId());
        captain.setUserId(cap.getId());
        captain.setOsuUserId(cap.getOsuUserId());
        captain.setUsername(cap.getUsername());
        captain.setDraftOrder(1);
        draftCaptainMapper.insert(captain);
        assertThatThrownBy(() -> draftCaptainMapper.insert(captain)).isInstanceOf(DuplicateKeyException.class);

        DraftPick pick = new DraftPick();
        pick.setSessionId(session.getId());
        pick.setTournamentId(t.getId());
        pick.setPickNumber(1);
        pick.setRoundNumber(1);
        pick.setPickInRound(1);
        pick.setTeamId(team.getId());
        pick.setCaptainUserId(cap.getId());
        pick.setRegistrationId(pickReg.getId());
        pick.setPickedUserId(pickUser.getId());
        pick.setPickedOsuUserId(pickUser.getOsuUserId());
        pick.setPickedUsername(pickUser.getUsername());
        pick.setPickedByUserId(cap.getId());
        pick.setStaffOverride(false);
        draftPickMapper.insert(pick);
        assertThat(draftPickMapper.countBySession(session.getId())).isEqualTo(1);
        assertThatThrownBy(() -> draftPickMapper.insert(pick)).isInstanceOf(DuplicateKeyException.class);

        DraftSession badRoster = new DraftSession();
        badRoster.setTournamentId(t.getId());
        badRoster.setStatus(DraftStatus.SETUP);
        badRoster.setRosterSize(1);
        badRoster.setCurrentPickNumber(1);
        assertThatThrownBy(() -> draftSessionMapper.insert(badRoster))
                .isInstanceOf(DataAccessException.class)
                .hasRootCauseInstanceOf(SQLException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).containsIgnoringCase("ck_draft_session_roster_size"));
    }

    @Test
    void coachTablesAndCoachDraftCaptainPersistWithConstraints() {
        User host = userService.ensureUser(5020L, "CoachHost");
        User coachUser = userService.ensureUser(5021L, "CoachOne");
        Tournament t = new Tournament();
        t.setName("Coach Mapper Cup");
        t.setRuleset(Ruleset.OSU);
        t.setFormat(TournamentFormat.TEAM_DRAFT);
        t.setDraftTiming(DraftTiming.BEFORE_QUALIFIERS);
        t.setDraftMode(DraftMode.COACH);
        t.setCoachEnabled(true);
        t.setStatus(TournamentStatus.REGISTRATION);
        t.setDescription("");
        t.setTeamMinSize(2);
        t.setTeamMaxSize(3);
        t.setSeedingMethod(SeedingMethod.Z_SCORE);
        t.setBracketType(BracketType.SINGLE_ELIMINATION);
        t.setCreatorUserId(host.getId());
        tournamentMapper.insert(t);
        Tournament loaded = tournamentMapper.findById(t.getId()).orElseThrow();
        assertThat(loaded.getDraftMode()).isEqualTo(DraftMode.COACH);
        assertThat(loaded.getCoachEnabled()).isTrue();

        CoachRegistration coachReg = new CoachRegistration();
        coachReg.setTournamentId(t.getId());
        coachReg.setUserId(coachUser.getId());
        coachReg.setOsuUserId(coachUser.getOsuUserId());
        coachReg.setUsername(coachUser.getUsername());
        coachReg.setRankValue(null);
        coachReg.setCoachNote("Experienced coach");
        coachReg.setStatus(RegistrationStatus.PENDING);
        coachRegistrationMapper.insert(coachReg);
        assertThat(coachReg.getId()).isNotNull();
        assertThatThrownBy(() -> coachRegistrationMapper.insert(coachReg)).isInstanceOf(DuplicateKeyException.class);

        Team team = new Team();
        team.setTournamentId(t.getId());
        team.setName("Coach Team");
        team.setNameKey("coach team");
        team.setDescription("");
        team.setCaptainUserId(coachUser.getId());
        team.setCoachUserId(coachUser.getId());
        team.setCoachRegistrationId(coachReg.getId());
        team.setStatus(TeamStatus.DRAFT);
        teamMapper.insert(team);

        TeamCoachProposal proposal = new TeamCoachProposal();
        proposal.setTournamentId(t.getId());
        proposal.setTeamId(team.getId());
        proposal.setCoachRegistrationId(coachReg.getId());
        proposal.setCoachUserId(coachUser.getId());
        proposal.setCoachOsuUserId(coachUser.getOsuUserId());
        proposal.setCoachUsername(coachUser.getUsername());
        proposal.setDirection(CoachProposalDirection.COACH_APPLY);
        proposal.setInitiatedByUserId(coachUser.getId());
        proposal.setMessage("Happy to coach");
        proposal.setStatus(JoinRequestStatus.PENDING);
        teamCoachProposalMapper.insert(proposal);
        assertThat(teamCoachProposalMapper.findByTeamId(team.getId())).hasSize(1);

        DraftSession session = new DraftSession();
        session.setTournamentId(t.getId());
        session.setStatus(DraftStatus.SETUP);
        session.setRosterSize(3);
        session.setCurrentPickNumber(1);
        draftSessionMapper.insert(session);

        // registration_id is nullable when coach_registration_id is present.
        DraftCaptain coachCaptain = new DraftCaptain();
        coachCaptain.setSessionId(session.getId());
        coachCaptain.setTournamentId(t.getId());
        coachCaptain.setTeamId(team.getId());
        coachCaptain.setRegistrationId(null);
        coachCaptain.setCoachRegistrationId(coachReg.getId());
        coachCaptain.setUserId(coachUser.getId());
        coachCaptain.setOsuUserId(coachUser.getOsuUserId());
        coachCaptain.setUsername(coachUser.getUsername());
        coachCaptain.setDraftOrder(1);
        draftCaptainMapper.insert(coachCaptain);
        assertThat(draftCaptainMapper.findBySessionAndCoachRegistration(session.getId(), coachReg.getId())).isPresent();

        // Check constraint rejects row with both registration_id and coach_registration_id null.
        DraftCaptain bad = new DraftCaptain();
        bad.setSessionId(session.getId());
        bad.setTournamentId(t.getId());
        bad.setTeamId(team.getId());
        bad.setRegistrationId(null);
        bad.setCoachRegistrationId(null);
        bad.setUserId(host.getId());
        bad.setOsuUserId(host.getOsuUserId());
        bad.setUsername(host.getUsername());
        bad.setDraftOrder(2);
        assertThatThrownBy(() -> draftCaptainMapper.insert(bad))
                .isInstanceOf(DataAccessException.class)
                .hasRootCauseInstanceOf(SQLException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).containsIgnoringCase("ck_draft_captain_source"));
    }

    private static Registration registration(long tournamentId, User player) {
        Registration reg = new Registration();
        reg.setTournamentId(tournamentId);
        reg.setUserId(player.getId());
        reg.setOsuUserId(player.getOsuUserId());
        reg.setUsername(player.getUsername());
        reg.setRankValue(1000);
        reg.setBadgeCount(0);
        reg.setBwsScore(BwsCalculator.calculate(1000, 0));
        reg.setStatus(RegistrationStatus.PENDING);
        reg.setCaptainVolunteer(false);
        reg.setPlayerNote("");
        return reg;
    }

    private static MappoolSlot slot(long mappoolId, SlotCategory category, int order) {
        MappoolSlot slot = new MappoolSlot();
        slot.setMappoolId(mappoolId);
        slot.setCategory(category);
        slot.setOrderIndex(order);
        slot.setLabel(category.name() + order);
        slot.setBeatmapId(1000L + order);
        slot.setArtist("A");
        slot.setTitle("T");
        slot.setVersion("V");
        slot.setMapper("M");
        slot.setCustomNote("");
        return slot;
    }
}
