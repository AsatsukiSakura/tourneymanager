package com.tourneymanager.icpc;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Optional;

@Mapper
public interface IcpcTeamRoomMapper {
    @Select("SELECT * FROM icpc_team_rooms WHERE tournament_id = #{tournamentId} ORDER BY id ASC")
    List<IcpcTeamRoom> findByTournament(long tournamentId);

    @Select("SELECT * FROM icpc_team_rooms WHERE tournament_id = #{tournamentId} AND entrant_id = #{entrantId}")
    Optional<IcpcTeamRoom> findByTournamentAndEntrant(@Param("tournamentId") long tournamentId,
                                                      @Param("entrantId") long entrantId);

    @Select("SELECT * FROM icpc_team_rooms WHERE tournament_id = #{tournamentId} AND entrant_id = #{entrantId} FOR UPDATE")
    Optional<IcpcTeamRoom> findByTournamentAndEntrantForUpdate(@Param("tournamentId") long tournamentId,
                                                               @Param("entrantId") long entrantId);

    @Select("SELECT * FROM icpc_team_rooms WHERE tournament_id = #{tournamentId} AND mp_match_id = #{mpMatchId}")
    Optional<IcpcTeamRoom> findByTournamentAndMpMatchId(@Param("tournamentId") long tournamentId,
                                                        @Param("mpMatchId") long mpMatchId);

    @Insert("""
            INSERT INTO icpc_team_rooms (
                tournament_id, entrant_id, mp_link, mp_match_id, last_imported_at, last_import_note
            ) VALUES (
                #{tournamentId}, #{entrantId}, #{mpLink}, #{mpMatchId}, #{lastImportedAt}, #{lastImportNote}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(IcpcTeamRoom room);

    @Update("""
            UPDATE icpc_team_rooms SET
                mp_link = #{mpLink},
                mp_match_id = #{mpMatchId},
                last_imported_at = #{lastImportedAt},
                last_import_note = #{lastImportNote},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id} AND tournament_id = #{tournamentId}
            """)
    int update(IcpcTeamRoom room);
}
