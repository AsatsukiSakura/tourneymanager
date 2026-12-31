package com.tourneymanager;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyMigrationTest {
    @Test
    void upgradeFromV3PreservesLegacyValuesAndArchivesDuplicatePicks() {
        String url = System.getenv("TOURNEY_EMPTY_UPGRADE_TEST_URL");
        var db = url == null
                ? new DriverManagerDataSource("jdbc:h2:mem:legacy;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "")
                : new DriverManagerDataSource(url, System.getenv("SPRING_DATASOURCE_USERNAME"),
                        System.getenv("SPRING_DATASOURCE_PASSWORD"));
        JdbcTemplate jdbc = new JdbcTemplate(db);
        Flyway.configure().dataSource(db).target("3").load().migrate();
        jdbc.update("INSERT INTO users (id,osu_user_id,username) VALUES (1,100,'Host')");
        jdbc.update("INSERT INTO tournaments (id,name,ruleset,description,creator_user_id) VALUES (1,'Cup','OSU','',1)");
        Flyway.configure().dataSource(db).target("5").load().migrate();
        jdbc.update("UPDATE tournaments SET format='BATTLE_ROYALE' WHERE id=1");
        jdbc.update("INSERT INTO entrants (id,tournament_id,kind,display_name) VALUES (1,1,'PLAYER','P')");
        jdbc.update("INSERT INTO br_rooms (id,tournament_id,code,name) VALUES (1,1,'A','Room')");
        jdbc.update("INSERT INTO br_room_players (tournament_id,room_id,entrant_id,pp_snapshot) VALUES (1,1,1,1234)");
        String pick = """
                INSERT INTO br_room_maps (tournament_id,room_id,source,owner_entrant_id,beatmap_id,artist,title,version)
                VALUES (1,1,'SELF_PICK',1,?,'Artist','Song','Extra')
                """;
        jdbc.update(pick, 101);
        jdbc.update(pick, 102);
        Flyway.configure().dataSource(db).target("9").load().migrate();
        jdbc.update("INSERT INTO tournaments (id,name,ruleset,description,creator_user_id,format,team_min_size,team_max_size) VALUES (2,'Old ICPC','OSU','',1,'ICPC',1,1)");
        jdbc.update("INSERT INTO icpc_configs (tournament_id,status) VALUES (2,'COMPLETED')");
        jdbc.update("INSERT INTO entrants (id,tournament_id,kind,display_name,status) VALUES (2,2,'TEAM','Old team','WITHDRAWN')");
        jdbc.update("INSERT INTO icpc_problems (id,tournament_id,code,sort_order,balloon_color,beatmap_id,artist,title,version) VALUES (1,2,'A',1,'#123456',100,'A','T','V')");
        jdbc.update("INSERT INTO icpc_attempts (tournament_id,entrant_id,problem_id,player_osu_user_id,player_username,score,attempted_at) VALUES (2,2,1,100,'P',600000,CURRENT_TIMESTAMP)");
        var flyway = Flyway.configure().dataSource(db).load();
        flyway.migrate();
        flyway.validate();
        assertThat(jdbc.queryForObject("SELECT display_name FROM icpc_start_roster WHERE tournament_id=2", String.class))
                .isEqualTo("Old team");
        assertThat(jdbc.queryForObject("SELECT beatmap_id FROM br_room_maps WHERE owner_entrant_id=1", Long.class))
                .isEqualTo(102L);
        assertThat(jdbc.queryForObject("SELECT legacy_owner_id FROM br_room_maps WHERE archived_pick=TRUE", Long.class))
                .isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT legacy_snapshot FROM br_room_players WHERE pp_snapshot IS NULL AND pp_source='LEGACY'",
                Integer.class)).isEqualTo(1234);
        assertThatThrownBy(() -> jdbc.update(pick, 103)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        jdbc.update("UPDATE tournaments SET max_bws=2147483647 WHERE id=1");
        assertThatThrownBy(() -> jdbc.update("UPDATE tournaments SET min_bws=-1 WHERE id=1"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
}
