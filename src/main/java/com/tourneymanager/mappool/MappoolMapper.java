package com.tourneymanager.mappool;

import org.apache.ibatis.annotations.*;

import java.util.Optional;

@Mapper
public interface MappoolMapper {
    @Select("SELECT * FROM mappools WHERE id = #{id}")
    Optional<Mappool> findById(long id);

    @Select("SELECT * FROM mappools WHERE stage_id = #{stageId}")
    Optional<Mappool> findByStageId(long stageId);

    @Insert("""
            INSERT INTO mappools (stage_id, name, description, published)
            VALUES (#{stageId}, #{name}, #{description}, #{published})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Mappool mappool);

    @Update("""
            UPDATE mappools SET name = #{name}, description = #{description}, updated_at = CURRENT_TIMESTAMP WHERE id = #{id}
            """)
    int update(Mappool mappool);

    @Update("""
            UPDATE mappools SET published = #{published}, published_at = #{publishedAt}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int updatePublished(Mappool mappool);
}
