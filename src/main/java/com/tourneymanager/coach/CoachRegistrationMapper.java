package com.tourneymanager.coach;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface CoachRegistrationMapper {
    @Select("SELECT * FROM coach_registrations WHERE tournament_id = #{id}")
    List<CoachRegistration> findByTournament(long id);

    @Select("SELECT * FROM coach_registrations WHERE id = #{id}")
    Optional<CoachRegistration> findById(long id);

    @Select("SELECT * FROM coach_registrations WHERE tournament_id = #{tournamentId} AND user_id = #{userId}")
    Optional<CoachRegistration> findByTournamentAndUserId(@Param("tournamentId") long tournamentId,
                                                          @Param("userId") long userId);

    @Select("SELECT * FROM coach_registrations WHERE tournament_id = #{tournamentId} AND osu_user_id = #{osuUserId}")
    Optional<CoachRegistration> findByTournamentAndOsuUserId(@Param("tournamentId") long tournamentId,
                                                             @Param("osuUserId") long osuUserId);

    @Select("""
            SELECT * FROM coach_registrations
            WHERE tournament_id = #{tournamentId} AND user_id = #{userId}
              AND status IN ('PENDING', 'APPROVED', 'WAITLISTED')
            """)
    Optional<CoachRegistration> findBlocking(@Param("tournamentId") long tournamentId,
                                             @Param("userId") long userId);

    @Select("""
            SELECT * FROM coach_registrations
            WHERE tournament_id = #{tournamentId} AND status = 'APPROVED'
            ORDER BY id
            """)
    List<CoachRegistration> findApproved(long tournamentId);

    @Select("""
            <script>
            SELECT * FROM coach_registrations
            WHERE tournament_id = #{tournamentId}
            <if test="status != null and status != ''">AND status = #{status}</if>
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<CoachRegistration> findPage(@Param("tournamentId") long tournamentId,
                                     @Param("status") String status,
                                     @Param("offset") int offset,
                                     @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM coach_registrations
            WHERE tournament_id = #{tournamentId}
            <if test="status != null and status != ''">AND status = #{status}</if>
            </script>
            """)
    long countPage(@Param("tournamentId") long tournamentId, @Param("status") String status);

    @Insert("""
            INSERT INTO coach_registrations (tournament_id, user_id, osu_user_id, username, rank_value, coach_note, status)
            VALUES (#{tournamentId}, #{userId}, #{osuUserId}, #{username}, #{rankValue}, COALESCE(#{coachNote}, ''), #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(CoachRegistration reg);

    @Update("""
            UPDATE coach_registrations
            SET username = #{username}, rank_value = #{rankValue}, coach_note = COALESCE(#{coachNote}, ''),
                status = 'PENDING', review_note = '', reviewed_by_user_id = NULL, reviewed_at = NULL,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int reapply(CoachRegistration reg);

    @Update("""
            UPDATE coach_registrations
            SET status = #{status}, review_note = COALESCE(#{reviewNote}, ''),
                reviewed_by_user_id = #{reviewedByUserId}, reviewed_at = CURRENT_TIMESTAMP,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int review(CoachRegistration reg);

    @Update("""
            UPDATE coach_registrations
            SET status = 'WITHDRAWN', updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int withdraw(long id);
}
