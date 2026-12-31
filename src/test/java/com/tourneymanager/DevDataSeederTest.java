package com.tourneymanager;

import com.tourneymanager.dev.DevDataSeeder;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verifies DevDataSeeder runs cleanly against a fresh H2 schema with seed-demo=true. */
@SpringBootTest(properties = {
        "tourney.dev.seed-demo=true",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.url=jdbc:h2:mem:tourneymanager-seed-test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@AutoConfigureMockMvc
@ActiveProfiles({"test", "dev"})
class DevDataSeederTest {
    @Autowired MockMvc mvc;
    @Autowired TournamentMapper tournamentMapper;
    @Autowired DevDataSeeder devDataSeeder;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    com.tourneymanager.osu.OsuApiClient osuApiClient;

    @Test
    void seedsAllDemoTournamentsIncludingCoachDraftAndPremadeCoachPool() throws Exception {
        mvc.perform(get("/api/tournaments").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(9));

        List<Tournament> drafts = tournamentMapper.findPage(true, null, null, null,
                TournamentFormat.TEAM_DRAFT.name(), null, "id ASC", 0, 20);
        assertThat(drafts).hasSize(2);

        Tournament captainDraft = drafts.stream()
                .filter(t -> "Summer Snake Draft 2026".equals(t.getName()))
                .findFirst().orElseThrow();
        assertThat(captainDraft.getCoachEnabled()).isFalse();
        mvc.perform(get("/api/tournaments/" + captainDraft.getId() + "/draft"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draftMode").value("CAPTAIN"))
                .andExpect(jsonPath("$.status").value("LIVE"))
                .andExpect(jsonPath("$.captains.length()").value(2))
                .andExpect(jsonPath("$.picks.length()").value(1))
                .andExpect(jsonPath("$.currentPickNumber").value(2))
                .andExpect(jsonPath("$.currentTurn.captainOsuUserId").value(2002));

        Tournament coachDraft = drafts.stream()
                .filter(t -> "Autumn Coach Draft 2026".equals(t.getName()))
                .findFirst().orElseThrow();
        assertThat(coachDraft.getCoachEnabled()).isTrue();
        mvc.perform(get("/api/tournaments/" + coachDraft.getId() + "/draft"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draftMode").value("COACH"))
                .andExpect(jsonPath("$.status").value("LIVE"))
                .andExpect(jsonPath("$.captains.length()").value(2))
                .andExpect(jsonPath("$.picks.length()").value(1))
                .andExpect(jsonPath("$.currentPickNumber").value(2))
                .andExpect(jsonPath("$.currentTurn.captainOsuUserId").value(3002));

        Tournament premade = tournamentMapper.findPage(true, null, null, null,
                TournamentFormat.TEAM_PREMADE.name(), null, "id ASC", 0, 20)
                .stream().findFirst().orElseThrow();
        assertThat(premade.getName()).isEqualTo("Spring Team Clash");
        assertThat(premade.getCoachEnabled()).isTrue();
        // Public coach pool exposes the 2 APPROVED coaches (CoachRen bound, CoachKira unbound).
        mvc.perform(get("/api/tournaments/" + premade.getId() + "/coaches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));

        // Verify MP5 S24 Group Clash (GROUP_STAGE + SPLIT_DOUBLE_ELIMINATION) and MP5 Xronicle Major 2026 (SWISS).
        Tournament groupCup = tournamentMapper.findPage(true, null, null, null, null, "MP5 S24", "id ASC", 0, 5)
                .stream().findFirst().orElseThrow();
        mvc.perform(get("/api/tournaments/" + groupCup.getId() + "/groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups.length()").value(2))
                .andExpect(jsonPath("$.totalMatches").value(20))
                .andExpect(jsonPath("$.completedMatches").value(20))
                .andExpect(jsonPath("$.readyForBracket").value(true));
        mvc.perform(get("/api/tournaments/" + groupCup.getId() + "/bracket"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bracketType").value("SPLIT_DOUBLE_ELIMINATION"))
                .andExpect(jsonPath("$.grandFinalResetEnabled").value(false))
                .andExpect(jsonPath("$.totalMatches").value(10));

        Tournament swissCup = tournamentMapper.findPage(true, null, null, null, null, "Xronicle", "id ASC", 0, 5)
                .stream().findFirst().orElseThrow();
        mvc.perform(get("/api/tournaments/" + swissCup.getId() + "/swiss"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("WIN_LOSS_BUCKET"))
                .andExpect(jsonPath("$.currentRound").value(4))
                .andExpect(jsonPath("$.standings.length()").value(16));

        // Verify MP5 2026 暑期吃鸡赛 (BATTLE_ROYALE) hidden self-pick privacy & completed lottery weights.
        Tournament brCup = tournamentMapper.findPage(true, null, null, null, "BATTLE_ROYALE", null, "id ASC", 0, 5)
                .stream().findFirst().orElseThrow();
        String brJson = mvc.perform(get("/api/tournaments/" + brCup.getId() + "/battle-royale"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        com.fasterxml.jackson.databind.JsonNode brNode = new com.fasterxml.jackson.databind.ObjectMapper().readTree(brJson);
        long roomAId = brNode.get("rooms").get(0).get("id").asLong();
        long roomBId = brNode.get("rooms").get(1).get("id").asLong();
        // Anonymous viewer on Room A must NOT see unrevealed SELF_PICK maps.
        mvc.perform(get("/api/tournaments/" + brCup.getId() + "/battle-royale/rooms/" + roomAId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.status").value("LIVE"))
                .andExpect(jsonPath("$.summary.hiddenSelfPickCount").isNumber());
        // Completed Room B has a winner & 11 games played.
        mvc.perform(get("/api/tournaments/" + brCup.getId() + "/battle-royale/rooms/" + roomBId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.status").value("COMPLETED"))
                .andExpect(jsonPath("$.summary.winnerDisplayName").isNotEmpty())
                .andExpect(jsonPath("$.games.length()").value(11));

        // Verify ICPC osu! 3h Marathon 2026 (ICPC) 13 maps (shuffled wide SR), 16 teams, freeze privacy & staff reveal.
        Tournament icpcCup = tournamentMapper.findPage(true, null, null, null, "ICPC", null, "id ASC", 0, 5)
                .stream().findFirst().orElseThrow();
        String icpcJson = mvc.perform(get("/api/tournaments/" + icpcCup.getId() + "/icpc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.config.status").value("LIVE"))
                .andExpect(jsonPath("$.config.scoreboardFrozen").value(true))
                .andExpect(jsonPath("$.showingFrozenTruth").value(false))
                .andExpect(jsonPath("$.problems.length()").value(13))
                .andExpect(jsonPath("$.standings.length()").value(16))
                .andReturn().getResponse().getContentAsString();
        com.fasterxml.jackson.databind.JsonNode icpcProbs = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(icpcJson).get("problems");
        List<Double> stars = new java.util.ArrayList<>();
        icpcProbs.forEach(p -> stars.add(p.get("starRating").asDouble()));
        assertThat(stars).anyMatch(sr -> sr < 4.5).anyMatch(sr -> sr > 8.0);
        List<Double> sortedStars = new java.util.ArrayList<>(stars);
        java.util.Collections.sort(sortedStars);
        assertThat(stars).isNotEqualTo(sortedStars);
        mvc.perform(get("/api/tournaments/" + icpcCup.getId() + "/icpc/attempts?includeFrozen=true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].masked").value(true));

        // Idempotent re-run does not duplicate tournaments.
        org.mockito.Mockito.clearInvocations(osuApiClient);
        devDataSeeder.seed();
        org.mockito.Mockito.verifyNoInteractions(osuApiClient);
        mvc.perform(get("/api/tournaments").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(9));
    }
}
