package com.tourneymanager.battleroyale;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface BrGameScoreMapper {
    @Select("SELECT * FROM br_game_scores WHERE game_id = #{gameId} ORDER BY rank_position ASC, id ASC")
    List<BrGameScore> findByGame(long gameId);

    @Insert("""
            INSERT INTO br_game_scores (
                game_id, entrant_id, raw_score, played_mods, bonus_applied, ez_applied,
                adjusted_score, rank_position, points_awarded, z_score, disconnected, proof_note
            ) VALUES (
                #{gameId}, #{entrantId}, #{rawScore}, #{playedMods}, #{bonusApplied}, #{ezApplied},
                #{adjustedScore}, #{rankPosition}, #{pointsAwarded}, #{zScore}, #{disconnected}, #{proofNote}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(BrGameScore score);

    @Delete("DELETE FROM br_game_scores WHERE game_id = #{gameId}")
    int deleteByGame(long gameId);
}
