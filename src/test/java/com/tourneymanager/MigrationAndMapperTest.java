package com.tourneymanager;

import com.tourneymanager.mappool.*;
import com.tourneymanager.registration.BwsCalculator;
import com.tourneymanager.registration.Registration;
import com.tourneymanager.registration.RegistrationMapper;
import com.tourneymanager.registration.RegistrationStatus;
import com.tourneymanager.support.ApiTestBase;
import com.tourneymanager.tournament.*;
import com.tourneymanager.user.User;
import com.tourneymanager.user.UserMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;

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

    @Test
    void flywayAppliedInitialMigration() {
        assertThat(flyway.info().current()).isNotNull();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("1");
        assertThat(flyway.info().pending()).isEmpty();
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
        assertThatThrownBy(() -> tournamentMapper.insert(bad)).isInstanceOf(DataIntegrityViolationException.class);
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
