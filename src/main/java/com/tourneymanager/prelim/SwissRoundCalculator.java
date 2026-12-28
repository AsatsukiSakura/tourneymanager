package com.tourneymanager.prelim;

import com.tourneymanager.bracket.BracketMatch;
import com.tourneymanager.common.ApiException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Database-free calculation. Suspend even an enclosing demo or test transaction. */
@Component
class SwissRoundCalculator {
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<SwissPlanner.PlannedSwissMatch> calculate(SwissStageConfig config, int round,
                                                          List<SwissEntry> entries, List<BracketMatch> history) {
        var standings = SwissStandingsCalculator.compute(config, entries, history);
        if (isStageCompleted(config, round - 1, true, standings)) {
            throw ApiException.conflict("SWISS_COMPLETED", "瑞士轮已全部结束");
        }
        var planned = SwissPlanner.pairRound(config, round, standings, history);
        if (planned.isEmpty()) throw ApiException.conflict("SWISS_COMPLETED", "没有可继续配对的参赛者");
        return planned;
    }

    static boolean isStageCompleted(SwissStageConfig config, int round, boolean allMatchesDone,
                                    List<SwissStandingsCalculator.SwissStandingRow> standings) {
        if (!allMatchesDone || standings.isEmpty() || round <= 0) return false;
        if (config.getMode() == SwissMode.WIN_LOSS_BUCKET) {
            return standings.stream().noneMatch(row -> row.status() == SwissEntrantStatus.ACTIVE);
        }
        return round >= config.getTotalRounds();
    }
}
