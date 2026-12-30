package com.tourneymanager.registration;

import com.tourneymanager.coach.CoachRegistration;
import com.tourneymanager.coach.CoachRegistrationMapper;
import com.tourneymanager.coach.CoachService;
import com.tourneymanager.common.ApiException;
import com.tourneymanager.team.Team;
import com.tourneymanager.team.TeamMapper;
import com.tourneymanager.team.TeamMember;
import com.tourneymanager.team.TeamMemberMapper;
import com.tourneymanager.tournament.Tournament;
import com.tourneymanager.tournament.TournamentFormat;
import com.tourneymanager.tournament.TournamentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RosterService {
    private final EntrantMapper entrantMapper;
    private final RegistrationMapper registrationMapper;
    private final TeamMapper teamMapper;
    private final TeamMemberMapper teamMemberMapper;
    private final CoachRegistrationMapper coachRegistrationMapper;
    private final TournamentService tournamentService;

    public record MemberView(long osuUserId, String username, Integer rank, BigDecimal bwsScore, String role) {
    }

    public record TeamInfo(long id, String name, String tag, String description,
                           CoachService.CoachInfo coach, List<MemberView> members) {
    }

    public record RosterEntry(long entrantId, Integer seed, String kind, String displayName, Long osuUserId,
                              Integer rank, BigDecimal bwsScore, TeamInfo team) {
    }

    public record RosterResponse(long tournamentId, TournamentFormat format, List<RosterEntry> entrants) {
    }

    public RosterResponse roster(long tournamentId) {
        Tournament tournament = tournamentService.requireVisible(tournamentId);
        List<Entrant> active = entrantMapper.findActiveByTournament(tournamentId);
        boolean teamMode = tournament.getFormat() == TournamentFormat.TEAM_PREMADE
                || tournament.getFormat() == TournamentFormat.ICPC
                || (tournament.getFormat() == TournamentFormat.TEAM_DRAFT
                && active.stream().anyMatch(e -> "TEAM".equals(e.getKind())));
        Map<Long, Registration> registrations = new HashMap<>();
        Map<Long, Team> teams = new HashMap<>();
        Map<Long, CoachRegistration> coaches = new HashMap<>();
        Map<Long, List<TeamMember>> membersByTeam = Map.of();
        if (teamMode) {
            teamMapper.findByTournament(tournamentId).forEach(team -> teams.put(team.getId(), team));
            membersByTeam = teamMemberMapper.findActiveByTournament(tournamentId).stream()
                    .collect(Collectors.groupingBy(TeamMember::getTeamId));
            coachRegistrationMapper.findByTournament(tournamentId).forEach(coach -> coaches.put(coach.getId(), coach));
        } else {
            registrationMapper.findByTournament(tournamentId).forEach(reg -> registrations.put(reg.getId(), reg));
        }
        List<RosterEntry> entries = new ArrayList<>();
        for (Entrant entrant : active) {
            if (!teamMode) {
                if (!"PLAYER".equals(entrant.getKind())) {
                    continue;
                }
                Registration reg = registrations.get(entrant.getRegistrationId());
                entries.add(new RosterEntry(entrant.getId(), entrant.getSeedValue(), "PLAYER",
                        entrant.getDisplayName(), entrant.getOsuUserId(),
                        reg == null ? null : reg.getRankValue(), reg == null ? null : reg.getBwsScore(), null));
            } else {
                if (!"TEAM".equals(entrant.getKind()) || entrant.getTeamId() == null) {
                    continue;
                }
                Team team = teams.get(entrant.getTeamId());
                if (team == null) throw ApiException.notFound("队伍不存在");
                List<MemberView> members = membersByTeam.getOrDefault(team.getId(), List.of()).stream()
                        .map(m -> new MemberView(m.getOsuUserId(), m.getUsername(), m.getRankValue(),
                                m.getBwsScore(), m.getMemberRole().name()))
                        .toList();
                CoachService.CoachInfo coachInfo = null;
                if (team.getCoachRegistrationId() != null) {
                    CoachRegistration cr = coaches.get(team.getCoachRegistrationId());
                    if (cr != null) {
                        coachInfo = new CoachService.CoachInfo(cr.getId(), cr.getOsuUserId(), cr.getUsername(), cr.getRankValue());
                    }
                }
                TeamInfo info = new TeamInfo(team.getId(), team.getName(), team.getTag(), team.getDescription(), coachInfo, members);
                entries.add(new RosterEntry(entrant.getId(), entrant.getSeedValue(), "TEAM",
                        entrant.getDisplayName(), null, null, null, info));
            }
        }
        return new RosterResponse(tournamentId, tournament.getFormat(), entries);
    }
}
