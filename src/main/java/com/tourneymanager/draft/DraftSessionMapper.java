package com.tourneymanager.draft;

import org.apache.ibatis.annotations.*;

import java.util.Optional;

@Mapper
public interface DraftSessionMapper {
    @Select("SELECT * FROM draft_sessions WHERE tournament_id = #{tournamentId}")
    Optional<DraftSession> findByTournamentId(long tournamentId);

    @Insert("""
            INSERT INTO draft_sessions (tournament_id, status, roster_size, current_pick_number,
                                        started_at, completed_at, finalized_at)
            VALUES (#{tournamentId}, #{status}, #{rosterSize}, #{currentPickNumber},
                    #{startedAt}, #{completedAt}, #{finalizedAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(DraftSession session);

    @Update("""
            UPDATE draft_sessions
            SET status = #{status},
                roster_size = #{rosterSize},
                current_pick_number = #{currentPickNumber},
                started_at = #{startedAt},
                completed_at = #{completedAt},
                finalized_at = #{finalizedAt},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(DraftSession session);
}
