package com.tourneymanager.prelim;

import com.tourneymanager.common.ApiException;
import com.tourneymanager.draft.DraftSessionMapper;
import com.tourneymanager.draft.DraftStatus;
import com.tourneymanager.registration.Entrant;
import com.tourneymanager.registration.EntrantMapper;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
@RequiredArgsConstructor
class PrelimRoster {
    private final EntrantMapper entrantMapper;
    private final DraftSessionMapper draftSessionMapper;

    List<Entrant> eligibleEntrants(Tournament tournament) {
        boolean draft = tournament.getFormat() == TournamentFormat.TEAM_DRAFT;
        if (draft && draftSessionMapper.findByTournamentId(tournament.getId())
                .filter(session -> session.getStatus() == DraftStatus.FINALIZED).isEmpty()) {
            return List.of();
        }
        // The mapper orders seeded entrants first, breaking ties by entrant ID.
        return entrantMapper.findActiveByTournament(tournament.getId()).stream()
                .filter(e -> !draft || "TEAM".equals(e.getKind()))
                .toList();
    }

    static boolean matches(List<Long> assigned, List<Entrant> eligible) {
        Set<Long> ids = new HashSet<>(assigned);
        return ids.size() == assigned.size() && ids.size() == eligible.size()
                && eligible.stream().allMatch(e -> ids.contains(e.getId()));
    }

    void requireUnchanged(Tournament tournament, List<Long> assigned) {
        if (!matches(assigned, eligibleEntrants(tournament))) {
            throw ApiException.conflict("PRELIM_ROSTER_CHANGED", "前置赛名单与当前参赛资格不一致，请裁判先处理退赛或递补");
        }
    }
}
