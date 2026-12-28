package com.tourneymanager.user;

import org.apache.ibatis.annotations.*;

import java.util.Optional;

@Mapper
public interface UserMapper {
    @Select("""
            SELECT u.osu_user_id, u.pp, u.updated_at FROM users u
            JOIN entrants e ON e.osu_user_id = u.osu_user_id
            WHERE e.tournament_id = #{id} AND u.pp IS NOT NULL
            """)
    java.util.List<User> findPpProfiles(long id);

    @Select("SELECT * FROM users WHERE osu_user_id = #{osuUserId}")
    Optional<User> findByOsuUserId(long osuUserId);

    @Select("SELECT * FROM users WHERE id = #{id}")
    Optional<User> findById(long id);

    @Select("""
            <script>
            SELECT id, osu_user_id, username FROM users WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    java.util.List<User> findByIds(@Param("ids") java.util.Set<Long> ids);

    @Insert("""
            INSERT INTO users (osu_user_id, username, avatar_url, country_code, pp, global_rank)
            VALUES (#{osuUserId}, #{username}, #{avatarUrl}, #{countryCode}, #{pp}, #{globalRank})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(User user);

    @Update("""
            UPDATE users
            SET username = #{username}, avatar_url = #{avatarUrl}, country_code = #{countryCode},
                pp = #{pp}, global_rank = #{globalRank}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int updateProfile(User user);

    @Update("""
            UPDATE users SET username = #{username}, updated_at = CURRENT_TIMESTAMP WHERE id = #{id}
            """)
    int updateUsername(@Param("id") long id, @Param("username") String username);
}
