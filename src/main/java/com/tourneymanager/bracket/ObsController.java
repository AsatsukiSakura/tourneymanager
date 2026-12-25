package com.tourneymanager.bracket;

import com.tourneymanager.common.ApiException;
import com.tourneymanager.mappool.Mappool;
import com.tourneymanager.mappool.MappoolMapper;
import com.tourneymanager.mappool.Stage;
import com.tourneymanager.mappool.StageMapper;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentService;
import com.tourneymanager.tournament.TournamentStatus;
import com.tourneymanager.tournament.Ruleset;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Public, read-only broadcast snapshot. Never exposes review notes or unpublished mappools. */
@RestController
@RequiredArgsConstructor
public class ObsController {
    private final TournamentService tournamentService;
    private final BracketMatchMapper matchMapper;
    private final BracketService bracketService;
    private final StageMapper stageMapper;
    private final MappoolMapper mappoolMapper;

    public record ObsTournament(long id, String name, Ruleset ruleset, TournamentFormat format, TournamentStatus status) {
    }

    public record ObsSnapshot(ObsTournament tournament, BracketService.MatchDetail match,
                              BracketService.MatchMappool mappool, String stageName, LocalDateTime generatedAt) {
    }

    @GetMapping("/api/obs/tournaments/{tournamentId}")
    public ObsSnapshot snapshot(@PathVariable long tournamentId, @RequestParam(required = false) Long matchId) {
        Tournament tournament = tournamentService.requireEntity(tournamentId);
        if (tournament.getStatus() == TournamentStatus.DRAFT) {
            throw ApiException.notFound("赛事不存在");
        }
        List<BracketMatch> matches = matchMapper.findByTournament(tournamentId);
        Optional<BracketMatch> selected;
        if (matchId != null) {
            selected = matches.stream().filter(m -> m.getId().equals(matchId)).findFirst();
            if (selected.isEmpty()) {
                throw ApiException.notFound("比赛不存在");
            }
        } else {
            selected = matches.stream().filter(m -> m.getStatus() == MatchStatus.LIVE).findFirst();
            if (selected.isEmpty()) {
                selected = matches.stream()
                        .filter(m -> m.getStatus() == MatchStatus.SCHEDULED && m.getEntrant1Id() != null && m.getEntrant2Id() != null)
                        .min(Comparator.comparing((BracketMatch m) -> m.getScheduledAt() == null ? LocalDateTime.MAX : m.getScheduledAt())
                                .thenComparing(BracketMatch::getId));
            }
            if (selected.isEmpty()) {
                selected = matches.stream()
                        .filter(m -> m.getStatus().terminal())
                        .max(Comparator.comparing((BracketMatch m) -> m.getCompletedAt() == null ? LocalDateTime.MIN : m.getCompletedAt())
                                .thenComparing(BracketMatch::getId));
            }
        }
        BracketService.MatchDetail detail = selected.map(m -> bracketService.buildDetail(m, false, false)).orElse(null);
        BracketService.MatchMappool pool = detail == null ? null : detail.mappool();
        String stageName = detail == null ? null : detail.stageName();
        if (detail == null) {
            // Use the published knockout pool furthest along in stage order.
            List<Stage> stages = stageMapper.findByTournament(tournamentId);
            for (int i = stages.size() - 1; i >= 0; i--) {
                Stage stage = stages.get(i);
                if (!stage.getType().knockout()) {
                    continue;
                }
                Mappool candidate = mappoolMapper.findByStageId(stage.getId()).orElse(null);
                if (candidate != null && Boolean.TRUE.equals(candidate.getPublished())) {
                    stageName = stage.getName();
                    pool = bracketService.toMatchMappool(candidate);
                    break;
                }
            }
        }
        return new ObsSnapshot(new ObsTournament(tournament.getId(), tournament.getName(), tournament.getRuleset(),
                tournament.getFormat(), tournament.getStatus()), detail, pool, stageName, LocalDateTime.now());
    }
}
