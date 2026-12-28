package com.tourneymanager.battleroyale;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface BrRoomMapper {
    @Select("SELECT * FROM br_rooms WHERE tournament_id = #{tournamentId} ORDER BY id ASC")
    List<BrRoom> findByTournament(long tournamentId);

    @Select("SELECT * FROM br_rooms WHERE id = #{id}")
    Optional<BrRoom> findById(long id);

    @Select("SELECT * FROM br_rooms WHERE id = #{id} FOR UPDATE")
    Optional<BrRoom> findByIdForUpdate(long id);

    @Insert("""
            INSERT INTO br_rooms (
                tournament_id, code, name, pp_band_label, scheduled_at, mp_link,
                status, self_picks_locked, fixed_maps_published,
                starting_player_count, current_round, total_rounds, winner_entrant_id, notes
            ) VALUES (
                #{tournamentId}, #{code}, #{name}, #{ppBandLabel}, #{scheduledAt}, #{mpLink},
                #{status}, #{selfPicksLocked}, #{fixedMapsPublished},
                #{startingPlayerCount}, #{currentRound}, #{totalRounds}, #{winnerEntrantId}, #{notes}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(BrRoom room);

    @Update("""
            UPDATE br_rooms SET
                code = #{code},
                name = #{name},
                pp_band_label = #{ppBandLabel},
                scheduled_at = #{scheduledAt},
                mp_link = #{mpLink},
                status = #{status},
                self_picks_locked = #{selfPicksLocked},
                fixed_maps_published = #{fixedMapsPublished},
                starting_player_count = #{startingPlayerCount},
                current_round = #{currentRound},
                total_rounds = #{totalRounds},
                winner_entrant_id = #{winnerEntrantId},
                notes = #{notes},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(BrRoom room);

    @Delete("DELETE FROM br_rooms WHERE id = #{id} AND tournament_id = #{tournamentId}")
    int delete(@Param("id") long id, @Param("tournamentId") long tournamentId);
}
