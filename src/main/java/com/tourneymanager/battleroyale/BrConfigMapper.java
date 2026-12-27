package com.tourneymanager.battleroyale;

import org.apache.ibatis.annotations.*;

import java.util.Optional;

@Mapper
public interface BrConfigMapper {
    @Select("SELECT * FROM br_configs WHERE tournament_id = #{tournamentId}")
    Optional<BrConfig> findByTournamentId(long tournamentId);

    @Insert("""
            INSERT INTO br_configs (
                tournament_id, scoring_formula, flow_preset,
                ensure_fixed_map_per_round, finale_fixed_map_last,
                bonus_multiplier, ez_multiplier, max_pp, max_star_rating,
                max_length_seconds, min_ar, max_ar, max_cs, lottery_min_round
            ) VALUES (
                #{tournamentId}, #{scoringFormula}, #{flowPreset},
                #{ensureFixedMapPerRound}, #{finaleFixedMapLast},
                #{bonusMultiplier}, #{ezMultiplier}, #{maxPp}, #{maxStarRating},
                #{maxLengthSeconds}, #{minAr}, #{maxAr}, #{maxCs}, #{lotteryMinRound}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(BrConfig config);

    @Update("""
            UPDATE br_configs SET
                scoring_formula = #{scoringFormula},
                flow_preset = #{flowPreset},
                ensure_fixed_map_per_round = #{ensureFixedMapPerRound},
                finale_fixed_map_last = #{finaleFixedMapLast},
                bonus_multiplier = #{bonusMultiplier},
                ez_multiplier = #{ezMultiplier},
                max_pp = #{maxPp},
                max_star_rating = #{maxStarRating},
                max_length_seconds = #{maxLengthSeconds},
                min_ar = #{minAr},
                max_ar = #{maxAr},
                max_cs = #{maxCs},
                lottery_min_round = #{lotteryMinRound},
                updated_at = CURRENT_TIMESTAMP
            WHERE tournament_id = #{tournamentId}
            """)
    int update(BrConfig config);
}
