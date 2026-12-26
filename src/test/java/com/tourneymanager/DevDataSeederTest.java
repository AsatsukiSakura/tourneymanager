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

/** Verifies DevDataSeeder runs cleanly against a fresh V1+V2 schema with seed-demo=true. */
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
    void seedsAllDemoTournamentsAndLiveSnakeDraft() throws Exception {
        mvc.perform(get("/api/tournaments").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4));

        List<Tournament> all = tournamentMapper.findPage(true, null, null, null,
                TournamentFormat.TEAM_DRAFT.name(), null, "id DESC", 0, 20);
        Tournament draftCup = all.stream().findFirst().orElseThrow();
        assertThat(draftCup.getName()).isEqualTo("Summer Snake Draft 2026");

        mvc.perform(get("/api/tournaments/" + draftCup.getId() + "/draft"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LIVE"))
                .andExpect(jsonPath("$.captains.length()").value(2))
                .andExpect(jsonPath("$.picks.length()").value(1))
                .andExpect(jsonPath("$.currentPickNumber").value(2))
                .andExpect(jsonPath("$.currentTurn.captainOsuUserId").value(2002));

        // Idempotent re-run does not duplicate tournaments.
        devDataSeeder.seed();
        mvc.perform(get("/api/tournaments").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4));
    }
}
