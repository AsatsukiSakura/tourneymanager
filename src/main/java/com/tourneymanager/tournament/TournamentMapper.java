package com.tourneymanager.tournament;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface TournamentMapper {
    record PageStats(long id, String creator, long entrants, long registrations, long teams) {}

    @Select("""
            <script>
            WITH page_ids AS (
                SELECT id, creator_user_id FROM tournaments WHERE id IN
                <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            )
            SELECT p.id, u.username AS creator, COALESCE(e.n, 0) AS entrants,
                   COALESCE(r.n, 0) AS registrations, COALESCE(t.n, 0) AS teams
            FROM page_ids p LEFT JOIN users u ON u.id = p.creator_user_id
            LEFT JOIN (SELECT tournament_id, COUNT(*) AS n FROM entrants
                       WHERE status = 'ACTIVE' AND tournament_id IN (SELECT id FROM page_ids)
                       GROUP BY tournament_id) e ON e.tournament_id = p.id
            LEFT JOIN (SELECT tournament_id, COUNT(*) AS n FROM registrations
                       WHERE tournament_id IN (SELECT id FROM page_ids)
                       GROUP BY tournament_id) r ON r.tournament_id = p.id
            LEFT JOIN (SELECT tournament_id, COUNT(*) AS n FROM teams
                       WHERE status = 'APPROVED' AND tournament_id IN (SELECT id FROM page_ids)
                       GROUP BY tournament_id) t ON t.tournament_id = p.id
            </script>
            """)
    @MapKey("id")
    java.util.Map<Long, PageStats> pageStats(@Param("ids") List<Long> ids);

    @Select("SELECT * FROM tournaments WHERE id = #{id}")
    Optional<Tournament> findById(long id);

    @Select("SELECT * FROM tournaments WHERE id = #{id} FOR UPDATE")
    Optional<Tournament> findByIdForUpdate(long id);

    @Select("SELECT * FROM tournaments WHERE id = (SELECT tournament_id FROM teams WHERE id = #{id}) FOR UPDATE")
    Optional<Tournament> lockByTeamId(long id);

    @Select("SELECT * FROM tournaments WHERE id = (SELECT tournament_id FROM qualifier_sessions WHERE id = #{id}) FOR UPDATE")
    Optional<Tournament> lockBySessionId(long id);

    @Update("UPDATE tournaments SET seeding_stale = TRUE WHERE id = #{id}")
    int markSeedsStale(long id);

    @Update("UPDATE tournaments SET seeding_stale = FALSE, seeded_stage_id = #{stageId}, seeded_method = #{method} WHERE id = #{id}")
    int publishSeeds(@Param("id") long id, @Param("stageId") long stageId, @Param("method") SeedingMethod method);

    @Select("""
            <script>
            SELECT * FROM tournaments
            WHERE 1 = 1
            <if test="publicOnly">AND status &lt;&gt; 'DRAFT'</if>
            <if test="mineUserId != null">
                AND (creator_user_id = #{mineUserId}
                     OR id IN (SELECT tournament_id FROM tournament_staff_roles WHERE user_id = #{mineUserId}))
            </if>
            <if test="status != null and status != ''">AND status = #{status}</if>
            <if test="ruleset != null and ruleset != ''">AND ruleset = #{ruleset}</if>
            <if test="format != null and format != ''">AND format = #{format}</if>
            <if test="q != null and q != ''">AND LOWER(name) LIKE CONCAT('%', LOWER(#{q}), '%')</if>
            ORDER BY ${orderBy}
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<Tournament> findPage(@Param("publicOnly") boolean publicOnly,
                              @Param("mineUserId") Long mineUserId,
                              @Param("status") String status,
                              @Param("ruleset") String ruleset,
                              @Param("format") String format,
                              @Param("q") String q,
                              @Param("orderBy") String orderBy,
                              @Param("offset") int offset,
                              @Param("limit") int limit);

    @Select("""
            <script>
            SELECT COUNT(*) FROM tournaments
            WHERE 1 = 1
            <if test="publicOnly">AND status &lt;&gt; 'DRAFT'</if>
            <if test="mineUserId != null">
                AND (creator_user_id = #{mineUserId}
                     OR id IN (SELECT tournament_id FROM tournament_staff_roles WHERE user_id = #{mineUserId}))
            </if>
            <if test="status != null and status != ''">AND status = #{status}</if>
            <if test="ruleset != null and ruleset != ''">AND ruleset = #{ruleset}</if>
            <if test="format != null and format != ''">AND format = #{format}</if>
            <if test="q != null and q != ''">AND LOWER(name) LIKE CONCAT('%', LOWER(#{q}), '%')</if>
            </script>
            """)
    long countPage(@Param("publicOnly") boolean publicOnly,
                   @Param("mineUserId") Long mineUserId,
                   @Param("status") String status,
                   @Param("ruleset") String ruleset,
                   @Param("format") String format,
                   @Param("q") String q);

    @Select("""
            SELECT * FROM tournaments
            WHERE creator_user_id = #{userId}
               OR id IN (SELECT tournament_id FROM tournament_staff_roles WHERE user_id = #{userId})
            ORDER BY id DESC
            """)
    List<Tournament> findMine(long userId);

    @Insert("""
            INSERT INTO tournaments (name, ruleset, format, draft_timing, draft_mode, coach_enabled, status, start_date, description,
                registration_opens_at, registration_closes_at, min_rank, max_rank, min_bws, max_bws,
                team_min_size, team_max_size, seeding_method, prelim_format, bracket_type, grand_final_reset_enabled, creator_user_id)
            VALUES (#{name}, #{ruleset}, #{format}, #{draftTiming}, #{draftMode}, COALESCE(#{coachEnabled}, FALSE), #{status}, #{startDate}, #{description},
                #{registrationOpensAt}, #{registrationClosesAt}, #{minRank}, #{maxRank}, #{minBws}, #{maxBws},
                #{teamMinSize}, #{teamMaxSize}, #{seedingMethod}, COALESCE(#{prelimFormat}, 'NONE'), #{bracketType}, COALESCE(#{grandFinalResetEnabled}, TRUE), #{creatorUserId})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Tournament tournament);

    @Update("""
            UPDATE tournaments
            SET name = #{name}, ruleset = #{ruleset}, format = #{format}, draft_timing = #{draftTiming},
                draft_mode = #{draftMode}, coach_enabled = COALESCE(#{coachEnabled}, FALSE),
                start_date = #{startDate}, description = #{description}, registration_opens_at = #{registrationOpensAt},
                registration_closes_at = #{registrationClosesAt}, min_rank = #{minRank}, max_rank = #{maxRank},
                min_bws = #{minBws}, max_bws = #{maxBws}, team_min_size = #{teamMinSize},
                team_max_size = #{teamMaxSize}, seeding_method = #{seedingMethod},
                prelim_format = COALESCE(#{prelimFormat}, 'NONE'), bracket_type = #{bracketType},
                grand_final_reset_enabled = COALESCE(#{grandFinalResetEnabled}, TRUE),
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(Tournament tournament);

    @Update("""
            UPDATE tournaments SET status = #{status}, updated_at = CURRENT_TIMESTAMP WHERE id = #{id} AND status = #{expected}
            """)
    int updateStatus(@Param("id") long id, @Param("expected") TournamentStatus expected, @Param("status") TournamentStatus status);
}
