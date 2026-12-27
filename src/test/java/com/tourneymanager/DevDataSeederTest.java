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

/** Verifies DevDataSeeder runs cleanly against a fresh V1+V2+V3 schema with seed-demo=true. */
@SpringBootTest(properties = {
        "tourney.dev.seed-demo=true",
        "spring.datasource.url=jdbc:h2:mem:tourneymanager-seed-test;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@AutoConfigureMockMvc
@ActiveProfiles({"test", "dev"})
class DevDataSeederTest {
    @Autowired MockMvc mvc;
    @Autowired TournamentMapper tournamentMapper;
    @Autowired DevDataSeeder devDataSeeder;

    @Test
    void seedsAllDemoTournamentsIncludingCoachDraftAndPremadeCoachPool() throws Exception {
        mvc.perform(get("/api/tournaments").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(5));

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

        // Idempotent re-run does not duplicate tournaments.
        devDataSeeder.seed();
        mvc.perform(get("/api/tournaments").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(5));
    }
}
