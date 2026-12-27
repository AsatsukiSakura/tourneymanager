package com.tourneymanager.team;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface TeamMapper {
    @Select("SELECT * FROM teams WHERE id = #{id}")
    Optional<Team> findById(long id);

    @Select("SELECT * FROM teams WHERE tournament_id = #{tournamentId} AND name_key = #{nameKey}")
    Optional<Team> findByTournamentAndNameKey(@Param("tournamentId") long tournamentId, @Param("nameKey") String nameKey);

    @Select("SELECT * FROM teams WHERE tournament_id = #{tournamentId} AND status = 'APPROVED' ORDER BY id")
    List<Team> findApproved(long tournamentId);

    @Select("""
            <script>
            SELECT * FROM teams WHERE tournament_id = #{tournamentId}
            <if test="status != null and status != ''">AND status = #{status}</if>
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<Team> findPage(@Param("tournamentId") long tournamentId, @Param("status") String status,
                        @Param("offset") int offset, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM teams WHERE tournament_id = #{tournamentId}
            <if test="status != null and status != ''">AND status = #{status}</if>
            </script>
            """)
    long countPage(@Param("tournamentId") long tournamentId, @Param("status") String status);

    @Select("SELECT * FROM teams WHERE tournament_id = #{tournamentId}")
    List<Team> findByTournament(long tournamentId);

    @Select("SELECT * FROM teams WHERE tournament_id = #{tournamentId} AND coach_user_id = #{coachUserId} AND status <> 'WITHDRAWN'")
    List<Team> findByTournamentAndCoachUser(@Param("tournamentId") long tournamentId,
                                            @Param("coachUserId") long coachUserId);

    @Insert("""
            INSERT INTO teams (tournament_id, name, name_key, tag, description, captain_user_id,
                               coach_user_id, coach_registration_id, status)
            VALUES (#{tournamentId}, #{name}, #{nameKey}, #{tag}, #{description}, #{captainUserId},
                    #{coachUserId}, #{coachRegistrationId}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Team team);

    @Update("""
            UPDATE teams SET name = #{name}, name_key = #{nameKey}, tag = #{tag}, description = #{description},
                updated_at = CURRENT_TIMESTAMP WHERE id = #{id}
            """)
    int updateDetails(Team team);

    @Update("""
            UPDATE teams SET status = #{status}, updated_at = CURRENT_TIMESTAMP WHERE id = #{id}
            """)
    int updateStatus(Team team);

    @Update("""
            UPDATE teams SET status = 'PENDING', review_note = '', reviewed_by_user_id = NULL,
                reviewed_at = NULL, updated_at = CURRENT_TIMESTAMP WHERE id = #{id}
            """)
    int submit(long id);

    @Update("""
            UPDATE teams SET status = #{status}, review_note = #{reviewNote},
                reviewed_by_user_id = #{reviewedByUserId}, reviewed_at = CURRENT_TIMESTAMP,
                updated_at = CURRENT_TIMESTAMP WHERE id = #{id}
            """)
    int review(Team team);

    @Update("""
            UPDATE teams SET coach_user_id = #{coachUserId}, coach_registration_id = #{coachRegistrationId},
                updated_at = CURRENT_TIMESTAMP WHERE id = #{id}
            """)
    int updateCoach(@Param("id") long id,
                    @Param("coachUserId") Long coachUserId,
                    @Param("coachRegistrationId") Long coachRegistrationId);

    @Update("""
            UPDATE teams SET captain_user_id = #{captainUserId}, updated_at = CURRENT_TIMESTAMP WHERE id = #{id}
            """)
    int updateCaptain(@Param("id") long id, @Param("captainUserId") long captainUserId);

    @Delete("DELETE FROM teams WHERE id = #{id}")
    int deleteById(long id);
}
