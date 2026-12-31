package com.tourneymanager.icpc;

import com.tourneymanager.registration.Entrant;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface IcpcRosterMapper {
    @Insert("""
            INSERT INTO icpc_start_roster (tournament_id, entrant_id, display_name)
            SELECT tournament_id, id, display_name FROM entrants
            WHERE tournament_id = #{tournamentId} AND kind = 'TEAM' AND status = 'ACTIVE'
            """)
    int capture(long tournamentId);

    @Select("""
            SELECT e.id, e.team_id, r.display_name FROM icpc_start_roster r
            JOIN entrants e ON e.id = r.entrant_id AND e.tournament_id = r.tournament_id
            WHERE r.tournament_id = #{tournamentId} ORDER BY e.id
            """)
    List<Entrant> findStarters(long tournamentId);

    @Delete("DELETE FROM icpc_start_roster WHERE tournament_id = #{tournamentId}")
    int clear(long tournamentId);
}
