package com.tourneymanager.prelim;

import org.apache.ibatis.annotations.*;

import java.util.Optional;

@Mapper
public interface GroupStageConfigMapper {
    @Select("SELECT * FROM group_stage_configs WHERE tournament_id = #{tournamentId}")
    Optional<GroupStageConfig> findByTournamentId(long tournamentId);

    @Insert("""
            INSERT INTO group_stage_configs (
                tournament_id, status, group_count, best_of, win_points, close_win_points,
                close_loss_points, loss_points, advance_wb_per_group, advance_lb_per_group, dual_mappool_mode
            ) VALUES (
                #{tournamentId}, #{status}, #{groupCount}, #{bestOf}, #{winPoints}, #{closeWinPoints},
                #{closeLossPoints}, #{lossPoints}, #{advanceWbPerGroup}, #{advanceLbPerGroup}, #{dualMappoolMode}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(GroupStageConfig config);

    @Update("""
            UPDATE group_stage_configs
            SET status = #{status}, group_count = #{groupCount}, best_of = #{bestOf},
                win_points = #{winPoints}, close_win_points = #{closeWinPoints},
                close_loss_points = #{closeLossPoints}, loss_points = #{lossPoints},
                advance_wb_per_group = #{advanceWbPerGroup}, advance_lb_per_group = #{advanceLbPerGroup},
                dual_mappool_mode = #{dualMappoolMode}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(GroupStageConfig config);
}
