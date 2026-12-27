package com.tourneymanager.prelim;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface SwissEntryMapper {
    @Select("SELECT * FROM swiss_entries WHERE tournament_id = #{tournamentId} ORDER BY initial_seed, id")
    List<SwissEntry> findByTournament(long tournamentId);

    @Insert("""
            INSERT INTO swiss_entries (tournament_id, entrant_id, initial_seed, tiebreak_order)
            VALUES (#{tournamentId}, #{entrantId}, #{initialSeed}, #{tiebreakOrder})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(SwissEntry entry);

    @Update("""
            UPDATE swiss_entries SET tiebreak_order = #{tiebreakOrder}, updated_at = CURRENT_TIMESTAMP
            WHERE tournament_id = #{tournamentId} AND entrant_id = #{entrantId}
            """)
    int updateTiebreakOrder(@Param("tournamentId") long tournamentId, @Param("entrantId") long entrantId,
                            @Param("tiebreakOrder") Integer tiebreakOrder);

    @Delete("DELETE FROM swiss_entries WHERE tournament_id = #{tournamentId}")
    int deleteByTournament(long tournamentId);
}
