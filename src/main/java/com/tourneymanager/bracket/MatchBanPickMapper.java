package com.tourneymanager.bracket;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface MatchBanPickMapper {
    @Select("SELECT * FROM match_banpicks WHERE match_id = #{matchId} ORDER BY action_order, id")
    List<MatchBanPick> findByMatchId(long matchId);

    @Select("SELECT * FROM match_banpicks WHERE id = #{id}")
    Optional<MatchBanPick> findById(long id);

    @Select("SELECT * FROM match_banpicks WHERE match_id = #{matchId} AND slot_id = #{slotId}")
    Optional<MatchBanPick> findByMatchAndSlot(@Param("matchId") long matchId, @Param("slotId") long slotId);

    @Select("SELECT COALESCE(MAX(action_order), 0) FROM match_banpicks WHERE match_id = #{matchId}")
    int maxActionOrder(long matchId);

    @Insert("""
            INSERT INTO match_banpicks (match_id, phase, action_order, entrant_id, slot_id)
            VALUES (#{matchId}, #{phase}, #{actionOrder}, #{entrantId}, #{slotId})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(MatchBanPick banPick);

    @Delete("DELETE FROM match_banpicks WHERE id = #{id} AND match_id = #{matchId}")
    int delete(@Param("id") long id, @Param("matchId") long matchId);

    @Select("SELECT COUNT(*) FROM match_banpicks b JOIN bracket_matches m ON m.id = b.match_id WHERE m.tournament_id = #{tournamentId}")
    long countByTournament(long tournamentId);
}
