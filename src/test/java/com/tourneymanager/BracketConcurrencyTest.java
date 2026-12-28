package com.tourneymanager;

import com.tourneymanager.bracket.BracketMatch;
import com.tourneymanager.bracket.BracketMatchMapper;
import com.tourneymanager.bracket.BracketSection;
import com.tourneymanager.support.ApiTestBase;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BracketConcurrencyTest extends ApiTestBase {
    @Autowired private TransactionTemplate transactions;
    @Autowired private BracketMatchMapper matches;
    @Autowired private JdbcTemplate jdbc;

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void concurrentSemifinalsPreserveBothWinnerAndLoserSlots(int first) throws Exception {
        String host = login(17100);
        long id = createTournament(host, null);
        String base = "/api/tournaments/" + id;
        var workers = Executors.newFixedThreadPool(2);
        try {
            setStatus(id, host, "REGISTRATION");
            for (long osu = 17101; osu <= 17104; osu++) {
                long reg = body(post(base + "/registrations", login(osu), Map.of("rank", 500))
                        .andExpect(status().isCreated())).get("id").asLong();
                post(base + "/registrations/" + reg + "/review", host, Map.of("status", "APPROVED"))
                        .andExpect(status().isOk());
            }
            setStatus(id, host, "QUALIFIERS");
            setStatus(id, host, "BRACKET");
            post(base + "/bracket/generate", host, Map.of("bestOf", 1, "bracketType", "DOUBLE_ELIMINATION"))
                    .andExpect(status().isOk());
            List<BracketMatch> semis = matches.findBySection(id, BracketSection.WINNERS.name()).stream()
                    .filter(m -> m.getRoundNumber() == 1).toList();
            String played = "/api/matches/" + semis.get(0).getId();
            post(played + "/start", host, null).andExpect(status().isOk());
            post(played + "/games", host, Map.of("beatmapId", 501, "entrant1Score", 200, "entrant2Score", 100))
                    .andExpect(status().isCreated());
            long finalId = semis.get(0).getNextMatchId();
            long losersId = semis.get(0).getLoserNextMatchId();
            CountDownLatch bothRead = new CountDownLatch(2);
            CountDownLatch firstPlaced = new CountDownLatch(1);
            var a = workers.submit(() -> settle(host, semis.get(first), bothRead, firstPlaced, true));
            var b = workers.submit(() -> settle(host, semis.get(1 - first), bothRead, firstPlaced, false));
            a.get(15, TimeUnit.SECONDS);
            b.get(15, TimeUnit.SECONDS);

            BracketMatch winners = matches.findById(finalId).orElseThrow();
            BracketMatch losers = matches.findById(losersId).orElseThrow();
            for (BracketMatch semi : semis) {
                assertThat(slot(winners, semi.getNextMatchSlot())).isEqualTo(semi.getEntrant1Id());
                assertThat(slot(losers, semi.getLoserNextMatchSlot())).isEqualTo(semi.getEntrant2Id());
            }
        } finally {
            workers.shutdownNow();
            workers.awaitTermination(5, TimeUnit.SECONDS);
            matches.clearKnockoutWiring(id);
            matches.deleteKnockoutByTournament(id);
            jdbc.update("DELETE FROM entrants WHERE tournament_id = ?", id);
            jdbc.update("DELETE FROM tournaments WHERE id = ?", id);
        }
    }

    private static Long slot(BracketMatch match, int number) {
        return number == 1 ? match.getEntrant1Id() : match.getEntrant2Id();
    }

    private void settle(String host, BracketMatch semi, CountDownLatch bothRead,
                        CountDownLatch firstPlaced, boolean first) {
        transactions.executeWithoutResult(tx -> {
            // Establish both InnoDB consistent-read snapshots before either slot is written.
            BracketMatch target = matches.findById(semi.getNextMatchId()).orElseThrow();
            assertThat(target.getEntrant1Id()).isNull();
            assertThat(target.getEntrant2Id()).isNull();
            bothRead.countDown();
            try {
                assertThat(bothRead.await(5, TimeUnit.SECONDS)).isTrue();
                if (!first) {
                    assertThat(firstPlaced.await(5, TimeUnit.SECONDS)).isTrue();
                }
                String path = "/api/matches/" + semi.getId();
                if (semi.getMatchNumber() == 1) {
                    post(path + "/finalize", host, null).andExpect(status().isOk());
                } else {
                    post(path + "/forfeit", host, Map.of("winnerEntrantId", semi.getEntrant1Id()))
                            .andExpect(status().isOk());
                }
                if (first) {
                    firstPlaced.countDown();
                }
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }
}
