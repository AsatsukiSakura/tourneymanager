package com.tourneymanager.battleroyale;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface BrRoomPlayerMapper {
    @Select("SELECT * FROM br_room_players WHERE room_id = #{roomId} ORDER BY id ASC")
    List<BrRoomPlayer> findByRoom(long roomId);

    @Select("SELECT * FROM br_room_players WHERE tournament_id = #{tournamentId} ORDER BY room_id ASC, id ASC")
    List<BrRoomPlayer> findByTournament(long tournamentId);

    @Select("SELECT * FROM br_room_players WHERE room_id = #{roomId} AND entrant_id = #{entrantId}")
    Optional<BrRoomPlayer> findByRoomAndEntrant(@Param("roomId") long roomId, @Param("entrantId") long entrantId);

    @Select("SELECT * FROM br_room_players WHERE tournament_id = #{tournamentId} AND entrant_id = #{entrantId}")
    Optional<BrRoomPlayer> findByTournamentAndEntrant(@Param("tournamentId") long tournamentId, @Param("entrantId") long entrantId);

    @Insert("""
            INSERT INTO br_room_players (
                tournament_id, room_id, entrant_id, pp_snapshot, pp_source, pp_ruleset, pp_captured_at, checked_in,
                status, eliminated_in_round, survived_rounds, manual_tiebreak_order
            ) VALUES (
                #{tournamentId}, #{roomId}, #{entrantId}, #{ppSnapshot}, #{ppSource}, #{ppRuleset}, #{ppCapturedAt}, #{checkedIn},
                #{status}, #{eliminatedInRound}, #{survivedRounds}, #{manualTiebreakOrder}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(BrRoomPlayer player);

    @Update("""
            UPDATE br_room_players SET
                pp_snapshot = #{ppSnapshot},
                pp_source = #{ppSource}, pp_ruleset = #{ppRuleset}, pp_captured_at = #{ppCapturedAt},
                checked_in = #{checkedIn},
                status = #{status},
                eliminated_in_round = #{eliminatedInRound},
                survived_rounds = #{survivedRounds},
                manual_tiebreak_order = #{manualTiebreakOrder},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(BrRoomPlayer player);

    @Delete("DELETE FROM br_room_players WHERE room_id = #{roomId} AND entrant_id = #{entrantId}")
    int delete(@Param("roomId") long roomId, @Param("entrantId") long entrantId);

    @Delete("DELETE FROM br_room_players WHERE tournament_id = #{tournamentId}")
    int deleteByTournament(long tournamentId);
}
