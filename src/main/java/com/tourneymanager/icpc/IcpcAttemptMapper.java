package com.tourneymanager.icpc;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Optional;

@Mapper
public interface IcpcAttemptMapper {
    // The scoring engine owns chronological ordering, including ties by attempt ID.
    @Select("SELECT * FROM icpc_attempts WHERE tournament_id = #{tournamentId}")
    List<IcpcAttempt> findByTournament(long tournamentId);

    @Select("SELECT * FROM icpc_attempts WHERE id = #{id} AND tournament_id = #{tournamentId}")
    Optional<IcpcAttempt> findById(@Param("id") long id, @Param("tournamentId") long tournamentId);

    @Select("SELECT COUNT(*) FROM icpc_attempts WHERE tournament_id = #{tournamentId}")
    long countByTournament(long tournamentId);

    @Select("SELECT COUNT(*) FROM icpc_attempts WHERE problem_id = #{problemId}")
    int countByProblem(long problemId);

    @Select("""
            SELECT COUNT(*) FROM icpc_attempts
            WHERE tournament_id = #{tournamentId}
              AND entrant_id = #{entrantId}
              AND mp_game_id = #{mpGameId}
              AND player_osu_user_id = #{playerOsuUserId}
            """)
    int countMpGameScore(@Param("tournamentId") long tournamentId,
                         @Param("entrantId") long entrantId,
                         @Param("mpGameId") long mpGameId,
                         @Param("playerOsuUserId") long playerOsuUserId);

    @Insert("""
            INSERT INTO icpc_attempts (
                tournament_id, entrant_id, problem_id,
                player_osu_user_id, player_username, score, accuracy, max_combo,
                played_mods, passed_map, attempted_at, mp_match_id, mp_game_id,
                simultaneous_player_count, status, source, notes
            ) VALUES (
                #{tournamentId}, #{entrantId}, #{problemId},
                #{playerOsuUserId}, #{playerUsername}, #{score}, #{accuracy}, #{maxCombo},
                #{playedMods}, #{passedMap}, #{attemptedAt}, #{mpMatchId}, #{mpGameId},
                #{simultaneousPlayerCount}, #{status}, #{source}, #{notes}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(IcpcAttempt attempt);

    @Update("""
            UPDATE icpc_attempts SET
                status = #{status},
                notes = #{notes},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id} AND tournament_id = #{tournamentId}
            """)
    int updateStatusAndNotes(@Param("id") long id,
                             @Param("tournamentId") long tournamentId,
                             @Param("status") IcpcAttemptStatus status,
                             @Param("notes") String notes);

    @Delete("DELETE FROM icpc_attempts WHERE tournament_id = #{tournamentId}")
    int deleteByTournament(long tournamentId);
}
