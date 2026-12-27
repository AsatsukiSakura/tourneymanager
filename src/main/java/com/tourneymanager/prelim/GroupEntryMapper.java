package com.tourneymanager.prelim;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface GroupEntryMapper {
    @Select("SELECT * FROM group_entries WHERE tournament_id = #{tournamentId} ORDER BY group_code, slot_number")
    List<GroupEntry> findByTournament(long tournamentId);

    @Insert("""
            INSERT INTO group_entries (tournament_id, group_code, slot_number, entrant_id, tiebreak_order)
            VALUES (#{tournamentId}, #{groupCode}, #{slotNumber}, #{entrantId}, #{tiebreakOrder})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(GroupEntry entry);

    @Update("""
            UPDATE group_entries SET tiebreak_order = #{tiebreakOrder}, updated_at = CURRENT_TIMESTAMP
            WHERE tournament_id = #{tournamentId} AND entrant_id = #{entrantId}
            """)
    int updateTiebreakOrder(@Param("tournamentId") long tournamentId, @Param("entrantId") long entrantId,
                            @Param("tiebreakOrder") Integer tiebreakOrder);

    @Delete("DELETE FROM group_entries WHERE tournament_id = #{tournamentId}")
    int deleteByTournament(long tournamentId);
}
