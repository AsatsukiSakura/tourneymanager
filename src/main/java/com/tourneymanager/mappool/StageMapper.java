package com.tourneymanager.mappool;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface StageMapper {
    @Select("SELECT * FROM stages WHERE id = #{id}")
    Optional<Stage> findById(long id);

    @Select("SELECT * FROM stages WHERE tournament_id = #{tournamentId} ORDER BY sort_order, id")
    List<Stage> findByTournament(long tournamentId);

    @Select("SELECT * FROM stages WHERE tournament_id = #{tournamentId} AND type = #{type}")
    Optional<Stage> findByTournamentAndType(@Param("tournamentId") long tournamentId, @Param("type") String type);

    @Select("SELECT COALESCE(MAX(sort_order), 0) FROM stages WHERE tournament_id = #{tournamentId}")
    int maxSortOrder(long tournamentId);

    @Insert("""
            INSERT INTO stages (tournament_id, name, type, sort_order)
            VALUES (#{tournamentId}, #{name}, #{type}, #{sortOrder})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Stage stage);

    @Update("""
            UPDATE stages SET name = #{name}, sort_order = #{sortOrder}, updated_at = CURRENT_TIMESTAMP WHERE id = #{id}
            """)
    int update(Stage stage);

    @Delete("DELETE FROM stages WHERE id = #{id}")
    int delete(long id);
}
