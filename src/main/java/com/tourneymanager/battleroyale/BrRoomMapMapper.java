package com.tourneymanager.battleroyale;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface BrRoomMapMapper {
    @Select("""
            SELECT * FROM br_room_maps WHERE tournament_id = #{id}
              AND (archived_pick = FALSE OR played_game_index IS NOT NULL)
            ORDER BY room_id, source, is_finale, id
            """)
    List<BrRoomMap> findByTournament(long id);

    @Delete("""
            DELETE FROM br_room_maps WHERE room_id = #{roomId} AND source = 'SELF_PICK'
              AND owner_entrant_id = #{entrantId} AND played_game_index IS NULL
            """)
    int withdrawPick(@Param("roomId") long roomId, @Param("entrantId") long entrantId);

    @Select("SELECT * FROM br_room_maps WHERE room_id = #{roomId} AND (archived_pick = FALSE OR played_game_index IS NOT NULL) ORDER BY source ASC, is_finale ASC, id ASC")
    List<BrRoomMap> findByRoom(long roomId);

    @Select("SELECT * FROM br_room_maps WHERE id = #{id}")
    Optional<BrRoomMap> findById(long id);

    @Select("SELECT * FROM br_room_maps WHERE room_id = #{roomId} AND source = 'SELF_PICK' AND owner_entrant_id = #{entrantId}")
    Optional<BrRoomMap> findSelfPick(@Param("roomId") long roomId, @Param("entrantId") long entrantId);

    @Insert("""
            INSERT INTO br_room_maps (
                tournament_id, room_id, source, owner_entrant_id, beatmap_id, beatmapset_id,
                artist, title, version, mapper, star_rating, total_length, bpm, ar, cs,
                fixed_mod, bonus_mod, forced_mod, is_finale, approved, review_note,
                revealed, played_in_round, played_game_index
            ) VALUES (
                #{tournamentId}, #{roomId}, #{source}, #{ownerEntrantId}, #{beatmapId}, #{beatmapsetId},
                #{artist}, #{title}, #{version}, #{mapper}, #{starRating}, #{totalLength}, #{bpm}, #{ar}, #{cs},
                #{fixedMod}, #{bonusMod}, #{forcedMod}, #{isFinale}, #{approved}, #{reviewNote},
                #{revealed}, #{playedInRound}, #{playedGameIndex}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(BrRoomMap map);

    @Update("""
            UPDATE br_room_maps SET
                beatmap_id = #{beatmapId},
                beatmapset_id = #{beatmapsetId},
                artist = #{artist},
                title = #{title},
                version = #{version},
                mapper = #{mapper},
                star_rating = #{starRating},
                total_length = #{totalLength},
                bpm = #{bpm},
                ar = #{ar},
                cs = #{cs},
                fixed_mod = #{fixedMod},
                bonus_mod = #{bonusMod},
                forced_mod = #{forcedMod},
                is_finale = #{isFinale},
                approved = #{approved},
                review_note = #{reviewNote},
                revealed = #{revealed},
                played_in_round = #{playedInRound},
                played_game_index = #{playedGameIndex},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(BrRoomMap map);

    @Update("""
            UPDATE br_room_maps SET
                revealed = CASE WHEN source = 'HOST_FIXED' THEN TRUE ELSE FALSE END,
                played_in_round = NULL,
                played_game_index = NULL,
                updated_at = CURRENT_TIMESTAMP
            WHERE room_id = #{roomId}
            """)
    int resetRoomMaps(long roomId);

    @Delete("DELETE FROM br_room_maps WHERE id = #{id} AND room_id = #{roomId}")
    int delete(@Param("id") long id, @Param("roomId") long roomId);
}
