package com.tourneymanager.mappool;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface MappoolSlotMapper {
    @Select("SELECT * FROM mappool_slots WHERE id = #{id} FOR UPDATE")
    Optional<MappoolSlot> lockById(long id);

    @Select("SELECT * FROM mappool_slots WHERE mappool_id = #{id} ORDER BY id FOR UPDATE")
    List<MappoolSlot> lockByPool(long id);

    @Select("""
            SELECT CASE WHEN EXISTS (SELECT 1 FROM qualifier_scores WHERE slot_id = #{id})
                OR EXISTS (SELECT 1 FROM match_games WHERE slot_id = #{id})
                OR EXISTS (SELECT 1 FROM match_banpicks WHERE slot_id = #{id})
                THEN 1 ELSE 0 END
            """)
    boolean referenced(long id);

    @Select("SELECT * FROM mappool_slots WHERE id = #{id}")
    Optional<MappoolSlot> findById(long id);

    @Select("SELECT * FROM mappool_slots WHERE mappool_id = #{mappoolId} ORDER BY id")
    List<MappoolSlot> findByMappoolId(long mappoolId);

    @Select("SELECT * FROM mappool_slots WHERE mappool_id = #{mappoolId} AND label = #{label}")
    Optional<MappoolSlot> findByMappoolAndLabel(@Param("mappoolId") long mappoolId, @Param("label") String label);

    @Select("SELECT * FROM mappool_slots WHERE mappool_id = #{mappoolId} AND category = #{category} AND order_index = #{orderIndex}")
    Optional<MappoolSlot> findByCategoryOrder(@Param("mappoolId") long mappoolId,
                                              @Param("category") String category,
                                              @Param("orderIndex") int orderIndex);

    @Select("SELECT COUNT(*) FROM mappool_slots WHERE mappool_id = #{mappoolId} AND category = #{category}")
    long countByCategory(@Param("mappoolId") long mappoolId, @Param("category") String category);

    @Select("SELECT COUNT(*) FROM mappool_slots WHERE mappool_id = #{mappoolId}")
    long countByMappool(long mappoolId);

    @Insert("""
            INSERT INTO mappool_slots (mappool_id, category, order_index, label, beatmap_id, beatmapset_id,
                artist, title, version, mapper, star_rating, mode, total_length, bpm, custom_note)
            VALUES (#{mappoolId}, #{category}, #{orderIndex}, #{label}, #{beatmapId}, #{beatmapsetId},
                #{artist}, #{title}, #{version}, #{mapper}, #{starRating}, #{mode}, #{totalLength}, #{bpm}, #{customNote})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(MappoolSlot slot);

    @Update("""
            UPDATE mappool_slots
            SET category = #{category}, order_index = #{orderIndex}, label = #{label}, beatmap_id = #{beatmapId},
                beatmapset_id = #{beatmapsetId}, artist = #{artist}, title = #{title}, version = #{version},
                mapper = #{mapper}, star_rating = #{starRating}, mode = #{mode}, total_length = #{totalLength},
                bpm = #{bpm}, custom_note = #{customNote}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(MappoolSlot slot);

    @Delete("DELETE FROM mappool_slots WHERE id = #{id}")
    int delete(long id);
}
