package com.tourneymanager.registration;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface RegistrationMapper {
    @Select("SELECT * FROM registrations WHERE id = #{id}")
    Optional<Registration> findById(long id);

    @Select("SELECT * FROM registrations WHERE tournament_id = #{tournamentId} AND osu_user_id = #{osuUserId}")
    Optional<Registration> findByTournamentAndOsuUserId(@Param("tournamentId") long tournamentId,
                                                        @Param("osuUserId") long osuUserId);

    @Select("SELECT * FROM registrations WHERE tournament_id = #{tournamentId} AND user_id = #{userId}")
    List<Registration> findByTournamentAndUserId(@Param("tournamentId") long tournamentId,
                                                 @Param("userId") long userId);

    @Select("""
            <script>
            SELECT * FROM registrations
            WHERE tournament_id = #{tournamentId}
            <if test="status != null and status != ''">AND status = #{status}</if>
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<Registration> findPage(@Param("tournamentId") long tournamentId, @Param("status") String status,
                                @Param("offset") int offset, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM registrations
            WHERE tournament_id = #{tournamentId}
            <if test="status != null and status != ''">AND status = #{status}</if>
            </script>
            """)
    long countPage(@Param("tournamentId") long tournamentId, @Param("status") String status);

    @Select("SELECT * FROM registrations WHERE tournament_id = #{tournamentId} AND status = 'APPROVED' ORDER BY id")
    List<Registration> findApproved(long tournamentId);

    @Select("SELECT COUNT(*) FROM registrations WHERE tournament_id = #{tournamentId}")
    long countByTournament(long tournamentId);

    @Select("SELECT * FROM registrations WHERE tournament_id = #{tournamentId}")
    List<Registration> findByTournament(long tournamentId);

    @Insert("""
            INSERT INTO registrations (tournament_id, user_id, osu_user_id, username, rank_value, badge_count,
                                       bws_score, status, captain_volunteer, player_note)
            VALUES (#{tournamentId}, #{userId}, #{osuUserId}, #{username}, #{rankValue}, #{badgeCount},
                    #{bwsScore}, #{status}, COALESCE(#{captainVolunteer}, FALSE), #{playerNote})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Registration registration);

    @Update("""
            UPDATE registrations
            SET rank_value = #{rankValue}, badge_count = #{badgeCount}, bws_score = #{bwsScore},
                username = #{username}, captain_volunteer = COALESCE(#{captainVolunteer}, FALSE), player_note = #{playerNote},
                status = 'PENDING', review_note = '', reviewed_by_user_id = NULL, reviewed_at = NULL,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id} AND status = #{status}
            """)
    int reapply(Registration registration);

    @Update("""
            UPDATE registrations
            SET status = #{reg.status}, review_note = #{reg.reviewNote},
                reviewed_by_user_id = #{reg.reviewedByUserId}, reviewed_at = CURRENT_TIMESTAMP,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{reg.id} AND status = #{expected}
            """)
    int review(@Param("reg") Registration registration, @Param("expected") RegistrationStatus expected);

    @Update("""
            UPDATE registrations SET status = 'WITHDRAWN', updated_at = CURRENT_TIMESTAMP WHERE id = #{id} AND status = #{expected}
            """)
    int withdraw(@Param("id") long id, @Param("expected") RegistrationStatus expected);
}
