package com.tourneymanager.prelim;

import org.apache.ibatis.annotations.*;

import java.util.Optional;

@Mapper
public interface SwissStageConfigMapper {
    @Select("SELECT * FROM swiss_stage_configs WHERE tournament_id = #{tournamentId}")
    Optional<SwissStageConfig> findByTournamentId(long tournamentId);

    @Insert("""
            INSERT INTO swiss_stage_configs (
                tournament_id, status, mode, total_rounds, wins_to_advance, losses_to_eliminate,
                best_of, advance_wb_count, advance_lb_count, pool1_until_round, current_round
            ) VALUES (
                #{tournamentId}, #{status}, #{mode}, #{totalRounds}, #{winsToAdvance}, #{lossesToEliminate},
                #{bestOf}, #{advanceWbCount}, #{advanceLbCount}, #{pool1UntilRound}, #{currentRound}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(SwissStageConfig config);

    @Update("""
            UPDATE swiss_stage_configs
            SET status = #{status}, mode = #{mode}, total_rounds = #{totalRounds},
                wins_to_advance = #{winsToAdvance}, losses_to_eliminate = #{lossesToEliminate},
                best_of = #{bestOf}, advance_wb_count = #{advanceWbCount}, advance_lb_count = #{advanceLbCount},
                pool1_until_round = #{pool1UntilRound}, current_round = #{currentRound},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(SwissStageConfig config);
}
