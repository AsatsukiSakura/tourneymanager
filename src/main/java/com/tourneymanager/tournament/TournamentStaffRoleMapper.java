package com.tourneymanager.tournament;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface TournamentStaffRoleMapper {
    @Select("SELECT * FROM tournament_staff_roles WHERE tournament_id = #{tournamentId} ORDER BY id")
    List<TournamentStaffRole> findByTournamentId(long tournamentId);

    @Select("SELECT * FROM tournament_staff_roles WHERE tournament_id = #{tournamentId} AND user_id = #{userId}")
    List<TournamentStaffRole> findForUser(@Param("tournamentId") long tournamentId, @Param("userId") long userId);

    @Select("""
            SELECT r.* FROM tournament_staff_roles r
            JOIN users u ON u.id = r.user_id
            WHERE u.osu_user_id = #{osuUserId}
            ORDER BY r.tournament_id, r.id
            """)
    List<TournamentStaffRole> findByOsuUserId(long osuUserId);

    @Select("SELECT * FROM tournament_staff_roles WHERE id = #{id}")
    Optional<TournamentStaffRole> findById(long id);

    @Select("""
            SELECT COUNT(*) FROM tournament_staff_roles
            WHERE tournament_id = #{tournamentId} AND role_name = #{roleName}
            """)
    long countByRole(@Param("tournamentId") long tournamentId, @Param("roleName") String roleName);

    @Insert("""
            INSERT INTO tournament_staff_roles (tournament_id, user_id, role_name, assigned_by_user_id)
            VALUES (#{tournamentId}, #{userId}, #{roleName}, #{assignedByUserId})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(TournamentStaffRole role);

    @Delete("DELETE FROM tournament_staff_roles WHERE id = #{id} AND tournament_id = #{tournamentId}")
    int delete(@Param("id") long id, @Param("tournamentId") long tournamentId);
}
