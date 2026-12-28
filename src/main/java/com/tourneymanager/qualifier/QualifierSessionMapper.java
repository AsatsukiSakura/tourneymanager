package com.tourneymanager.qualifier;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface QualifierSessionMapper {
    @Select("SELECT * FROM qualifier_sessions WHERE id = #{id}")
    Optional<QualifierSession> findById(long id);

    @Select("SELECT * FROM qualifier_sessions WHERE id = #{id} FOR UPDATE")
    Optional<QualifierSession> findByIdForUpdate(long id);

    @Select("SELECT * FROM qualifier_sessions WHERE tournament_id = #{tournamentId} ORDER BY id DESC")
    List<QualifierSession> findByTournament(long tournamentId);

    @Select("SELECT * FROM qualifier_sessions WHERE stage_id = #{stageId} ORDER BY id")
    List<QualifierSession> findByStage(long stageId);

    @Select("SELECT COUNT(*) FROM qualifier_sessions WHERE stage_id = #{stageId}")
    long countByStage(long stageId);

    @Insert("""
            INSERT INTO qualifier_sessions (tournament_id, stage_id, name, mp_link, mp_match_id, status,
                played_at, created_by_user_id)
            VALUES (#{tournamentId}, #{stageId}, #{name}, #{mpLink}, #{mpMatchId}, #{status}, #{playedAt}, #{createdByUserId})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(QualifierSession session);

    @Update("""
            UPDATE qualifier_sessions
            SET name = #{name}, mp_link = #{mpLink}, mp_match_id = #{mpMatchId}, status = #{status},
                played_at = #{playedAt}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(QualifierSession session);
}
