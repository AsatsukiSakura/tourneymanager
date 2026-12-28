package com.tourneymanager.battleroyale;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface BrGameRosterMapper {
    @Insert("""
            INSERT INTO br_game_roster (game_id, entrant_id)
            SELECT #{gameId}, entrant_id FROM br_room_players
            WHERE room_id = #{roomId} AND status = 'ALIVE'
            """)
    int snapshotRoster(@Param("gameId") long gameId, @Param("roomId") long roomId);

    @Select("SELECT entrant_id FROM br_game_roster WHERE game_id = #{gameId} ORDER BY entrant_id")
    List<Long> findRoster(long gameId);
}
