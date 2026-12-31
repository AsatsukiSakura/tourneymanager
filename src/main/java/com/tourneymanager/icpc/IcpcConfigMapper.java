package com.tourneymanager.icpc;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Optional;

@Mapper
public interface IcpcConfigMapper {
    @Select("SELECT * FROM icpc_configs WHERE tournament_id = #{tournamentId}")
    Optional<IcpcConfig> findByTournament(long tournamentId);

    @Select("SELECT * FROM icpc_configs WHERE tournament_id = #{tournamentId} FOR UPDATE")
    Optional<IcpcConfig> findByTournamentForUpdate(long tournamentId);

    @Insert("""
            INSERT INTO icpc_configs (
                tournament_id, status, contest_start_at, contest_end_at, duration_minutes,
                solvers_required, pass_score_threshold, penalty_score_threshold,
                wrong_attempt_penalty_minutes, max_simultaneous_players, freeze_minutes_before_end,
                problems_published, scoreboard_unfrozen, notes
            ) VALUES (
                #{tournamentId}, #{status}, #{contestStartAt}, #{contestEndAt}, #{durationMinutes},
                #{solversRequired}, #{passScoreThreshold}, #{penaltyScoreThreshold},
                #{wrongAttemptPenaltyMinutes}, #{maxSimultaneousPlayers}, #{freezeMinutesBeforeEnd},
                #{problemsPublished}, #{scoreboardUnfrozen}, #{notes}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(IcpcConfig config);

    @Update("UPDATE icpc_configs SET revision = revision + 1 WHERE tournament_id = #{tournamentId}")
    int bumpRevision(long tournamentId);

    @Update("""
            UPDATE icpc_configs SET
                status = #{status}, revision = revision + 1, run_number = #{runNumber},
                contest_start_at = #{contestStartAt},
                contest_end_at = #{contestEndAt},
                duration_minutes = #{durationMinutes},
                solvers_required = #{solversRequired},
                pass_score_threshold = #{passScoreThreshold},
                penalty_score_threshold = #{penaltyScoreThreshold},
                wrong_attempt_penalty_minutes = #{wrongAttemptPenaltyMinutes},
                max_simultaneous_players = #{maxSimultaneousPlayers},
                freeze_minutes_before_end = #{freezeMinutesBeforeEnd},
                problems_published = #{problemsPublished},
                scoreboard_unfrozen = #{scoreboardUnfrozen},
                notes = #{notes},
                updated_at = CURRENT_TIMESTAMP
            WHERE tournament_id = #{tournamentId}
            """)
    int update(IcpcConfig config);
}
