package com.tourneymanager.bracket;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface MatchGameMapper {
    @Select("""
            SELECT g.* FROM match_games g JOIN bracket_matches m ON m.id = g.match_id
            WHERE m.tournament_id = #{tournamentId} AND m.section = 'GROUP'
              AND m.status IN ('COMPLETED','FORFEIT') AND g.status = 'ACTIVE'
            ORDER BY g.match_id, g.game_index
            """)
    List<MatchGame> findActiveGroupGames(long tournamentId);

    @Select("SELECT * FROM match_games WHERE id = #{id}")
    Optional<MatchGame> findById(long id);

    @Select("SELECT * FROM match_games WHERE match_id = #{matchId} ORDER BY game_index")
    List<MatchGame> findByMatchId(long matchId);

    @Select("SELECT * FROM match_games WHERE match_id = #{matchId} AND slot_id = #{slotId} ORDER BY game_index DESC")
    List<MatchGame> findByMatchAndSlot(@Param("matchId") long matchId, @Param("slotId") long slotId);

    @Select("SELECT COUNT(*) FROM match_games WHERE match_id = #{matchId} AND mp_game_id = #{mpGameId}")
    long countByMpGameId(@Param("matchId") long matchId, @Param("mpGameId") long mpGameId);

    @Select("SELECT COALESCE(MAX(game_index), 0) FROM match_games WHERE match_id = #{matchId}")
    int maxGameIndex(long matchId);

    @Select("""
            <script>
            SELECT match_id, COUNT(*) AS total_count,
                   SUM(CASE WHEN status = 'DISCONNECT_REVIEW' OR (status = 'ACTIVE' AND winner_entrant_id IS NULL) THEN 1 ELSE 0 END) AS pending_count
            FROM match_games
            WHERE match_id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            GROUP BY match_id
            </script>
            """)
    List<GameCounts> countsByMatchIds(@Param("ids") List<Long> ids);

    @Select("SELECT COUNT(*) FROM match_games g JOIN bracket_matches m ON m.id = g.match_id WHERE m.tournament_id = #{tournamentId}")
    long countByTournament(long tournamentId);

    @Insert("""
            INSERT INTO match_games (match_id, game_index, slot_id, beatmap_id, beatmap_title, mods,
                entrant1_score, entrant2_score, winner_entrant_id, status, review_note, mp_game_id)
            VALUES (#{matchId}, #{gameIndex}, #{slotId}, #{beatmapId}, #{beatmapTitle}, #{mods},
                #{entrant1Score}, #{entrant2Score}, #{winnerEntrantId}, #{status}, #{reviewNote}, #{mpGameId})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(MatchGame game);

    @Update("""
            UPDATE match_games
            SET slot_id = #{slotId}, beatmap_id = #{beatmapId}, beatmap_title = #{beatmapTitle}, mods = #{mods},
                entrant1_score = #{entrant1Score}, entrant2_score = #{entrant2Score}, winner_entrant_id = #{winnerEntrantId},
                status = #{status}, review_note = #{reviewNote}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(MatchGame game);

    @Delete("DELETE FROM match_games WHERE id = #{id}")
    int delete(long id);
}
