package com.tourneymanager.tournament;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class TournamentService {
    private final TournamentRepository repository;

    public TournamentService(TournamentRepository repository) {
        this.repository = repository;
    }

    public List<Tournament> list() {
        return repository.findAll();
    }

    public Tournament get(long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "赛事不存在"));
    }

    @Transactional
    public Tournament create(String name, Ruleset ruleset, LocalDate startDate, String description) {
        long id = repository.create(name, ruleset, startDate, description);
        return get(id);
    }

    public List<Participant> participants(long tournamentId) {
        get(tournamentId);
        return repository.findParticipants(tournamentId);
    }

    @Transactional
    public Participant addParticipant(long tournamentId, long osuUserId, String username) {
        get(tournamentId);
        return repository.addParticipant(tournamentId, osuUserId, username);
    }

    @Transactional
    public void removeParticipant(long tournamentId, long participantId) {
        if (!repository.removeParticipant(tournamentId, participantId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "本赛事中不存在该选手");
        }
    }
}
