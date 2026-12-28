package com.tourneymanager.battleroyale;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface BrRoomGameMapper {
    @Select("""
            SELECT g.* FROM br_room_games g JOIN br_rooms r ON r.id = g.room_id
            WHERE r.tournament_id = #{id} ORDER BY g.room_id, g.game_index
            """)
    List<BrRoomGame> findByTournament(long id);

    @Select("SELECT * FROM br_room_games WHERE room_id = #{roomId} ORDER BY game_index ASC")
    List<BrRoomGame> findByRoom(long roomId);

    @Select("SELECT * FROM br_room_games WHERE id = #{id}")
    Optional<BrRoomGame> findById(long id);

    @Insert("""
            INSERT INTO br_room_games (
                room_id, round_number, game_index, round_game_index, map_id, alive_count, status, mp_game_id, notes
            ) VALUES (
                #{roomId}, #{roundNumber}, #{gameIndex}, #{roundGameIndex}, #{mapId}, #{aliveCount}, #{status}, #{mpGameId}, #{notes}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(BrRoomGame game);

    @Update("""
            UPDATE br_room_games SET
                map_id = #{mapId},
                alive_count = #{aliveCount},
                status = #{status},
                mp_game_id = #{mpGameId},
                notes = #{notes},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(BrRoomGame game);

    @Delete("DELETE FROM br_room_games WHERE room_id = #{roomId}")
    int deleteByRoom(long roomId);
}
