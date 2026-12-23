package com.tourneymanager.qualifier;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface QualifierScoreMapper {
    @Select("SELECT * FROM qualifier_scores WHERE session_id = #{sessionId} ORDER BY entrant_id, slot_id")
    List<QualifierScore> findBySessionId(long sessionId);

    @Select("SELECT COUNT(*) FROM qualifier_scores WHERE session_id = #{sessionId}")
    long countBySession(long sessionId);

    @Select("""
            SELECT * FROM qualifier_scores
            WHERE session_id = #{sessionId} AND entrant_id = #{entrantId} AND slot_id = #{slotId}
            """)
    Optional<QualifierScore> findOne(@Param("sessionId") long sessionId, @Param("entrantId") long entrantId,
                                     @Param("slotId") long slotId);

    @Select("""
            SELECT s.* FROM qualifier_scores s
            JOIN qualifier_sessions q ON q.id = s.session_id
            WHERE s.tournament_id = #{tournamentId} AND s.stage_id = #{stageId} AND q.status <> 'VOID'
            ORDER BY s.entrant_id, s.slot_id
            """)
    List<QualifierScore> findByTournamentStage(@Param("tournamentId") long tournamentId, @Param("stageId") long stageId);

    @Insert("""
            INSERT INTO qualifier_scores (tournament_id, stage_id, session_id, entrant_id, slot_id, score_value,
                accuracy, max_combo, mods, game_index, source)
            VALUES (#{tournamentId}, #{stageId}, #{sessionId}, #{entrantId}, #{slotId}, #{scoreValue},
                #{accuracy}, #{maxCombo}, #{mods}, #{gameIndex}, #{source})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(QualifierScore score);

    @Update("""
            UPDATE qualifier_scores
            SET score_value = #{scoreValue}, accuracy = #{accuracy}, max_combo = #{maxCombo}, mods = #{mods},
                game_index = #{gameIndex}, source = #{source}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(QualifierScore score);

    @Delete("DELETE FROM qualifier_scores WHERE session_id = #{sessionId} AND entrant_id = #{entrantId} AND slot_id = #{slotId}")
    int deleteOne(@Param("sessionId") long sessionId, @Param("entrantId") long entrantId, @Param("slotId") long slotId);
}
