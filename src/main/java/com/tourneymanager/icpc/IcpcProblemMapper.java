package com.tourneymanager.icpc;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Optional;

@Mapper
public interface IcpcProblemMapper {
    @Select("SELECT * FROM icpc_problems WHERE tournament_id = #{tournamentId} ORDER BY sort_order ASC, id ASC")
    List<IcpcProblem> findByTournament(long tournamentId);

    @Select("SELECT * FROM icpc_problems WHERE id = #{id}")
    Optional<IcpcProblem> findById(long id);

    @Select("SELECT * FROM icpc_problems WHERE tournament_id = #{tournamentId} AND beatmap_id = #{beatmapId}")
    Optional<IcpcProblem> findByTournamentAndBeatmap(@Param("tournamentId") long tournamentId,
                                                     @Param("beatmapId") long beatmapId);

    @Select("SELECT COUNT(*) FROM icpc_problems WHERE tournament_id = #{tournamentId}")
    int countByTournament(long tournamentId);

    @Insert("""
            INSERT INTO icpc_problems (
                tournament_id, code, sort_order, balloon_color,
                beatmap_id, beatmapset_id, artist, title, version, mapper,
                star_rating, total_length, bpm, mod_spec, map_status, notes
            ) VALUES (
                #{tournamentId}, #{code}, #{sortOrder}, #{balloonColor},
                #{beatmapId}, #{beatmapsetId}, #{artist}, #{title}, #{version}, #{mapper},
                #{starRating}, #{totalLength}, #{bpm}, #{modSpec}, #{mapStatus}, #{notes}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(IcpcProblem problem);

    @Update("""
            UPDATE icpc_problems SET
                code = #{code},
                sort_order = #{sortOrder},
                balloon_color = #{balloonColor},
                beatmap_id = #{beatmapId},
                beatmapset_id = #{beatmapsetId},
                artist = #{artist},
                title = #{title},
                version = #{version},
                mapper = #{mapper},
                star_rating = #{starRating},
                total_length = #{totalLength},
                bpm = #{bpm},
                mod_spec = #{modSpec},
                map_status = #{mapStatus},
                notes = #{notes},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id} AND tournament_id = #{tournamentId}
            """)
    int update(IcpcProblem problem);

    @Delete("DELETE FROM icpc_problems WHERE id = #{id} AND tournament_id = #{tournamentId}")
    int delete(@Param("id") long id, @Param("tournamentId") long tournamentId);
}
