package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.tourneymanager.support.ApiTestBase;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Stages, mappool publication rules, qualifier sessions, score entry and seeding formulas. */
class MappoolAndQualifierApiTest extends ApiTestBase {
    private String host;
    private String mappooler;
    private String referee;
    private long tournamentId;
    private long stageId;
    private long mappoolId;
    private final Map<String, Long> slots = new HashMap<>();
    private final Map<String, Long> entrants = new HashMap<>();

    private String slotJson(String category, int order, long beatmapId) {
        return "{\"category\":\"" + category + "\",\"orderIndex\":" + order + ",\"beatmapId\":" + beatmapId
                + ",\"artist\":\"Artist\",\"title\":\"Title " + beatmapId + "\",\"version\":\"Insane\",\"mapper\":\"Mapper\","
                + "\"starRating\":5.25,\"totalLength\":120,\"bpm\":180}";
    }

    /** Builds a QUALIFIERS-stage tournament with three approved players A/B/C and a pool NM1, HD1, TB. */
    private void setUpQualifiers() throws Exception {
        host = login(400L);
        mappooler = login(401L);
        referee = login(402L);
        tournamentId = createTournament(host, null);
        post("/api/tournaments/" + tournamentId + "/staff", host, "{\"osuUserId\":401,\"role\":\"MAPPOOLER\"}").andExpect(status().isCreated());
        post("/api/tournaments/" + tournamentId + "/staff", host, "{\"osuUserId\":402,\"role\":\"REFEREE\"}").andExpect(status().isCreated());
        setStatus(tournamentId, host, "REGISTRATION");
        String[] names = {"A", "B", "C"};
        for (int i = 0; i < names.length; i++) {
            long osuId = 410L + i;
            String player = login(osuId);
            long regId = body(post("/api/tournaments/" + tournamentId + "/registrations", player, "{\"rank\":" + (1000 + i) + "}")
                    .andExpect(status().isCreated())).get("id").asLong();
            JsonNode reviewed = body(post("/api/tournaments/" + tournamentId + "/registrations/" + regId + "/review", host,
                    "{\"status\":\"APPROVED\"}").andExpect(status().isOk()));
            entrants.put(names[i], reviewed.get("entrantId").asLong());
        }
        JsonNode stage = body(post("/api/tournaments/" + tournamentId + "/stages", mappooler,
                "{\"name\":\"Qualifiers\",\"type\":\"QUALIFIERS\"}").andExpect(status().isCreated()));
        stageId = stage.get("id").asLong();
        mappoolId = stage.at("/mappool/id").asLong();
        assertThat(stage.at("/mappool/published").asBoolean()).isFalse();
        slots.put("NM1", body(post("/api/mappools/" + mappoolId + "/slots", mappooler, slotJson("NM", 1, 1001))
                .andExpect(status().isCreated())).get("id").asLong());
        slots.put("HD1", body(post("/api/mappools/" + mappoolId + "/slots", mappooler, slotJson("HD", 1, 1002))
                .andExpect(status().isCreated())).get("id").asLong());
        slots.put("TB", body(post("/api/mappools/" + mappoolId + "/slots", mappooler, slotJson("TB", 1, 1003))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.label").value("TB"))).get("id").asLong());
        post("/api/mappools/" + mappoolId + "/publish", mappooler, null).andExpect(status().isOk());
        setStatus(tournamentId, host, "QUALIFIERS");
    }

    private long session(String name) throws Exception {
        return body(post("/api/tournaments/" + tournamentId + "/qualifier-sessions", referee,
                "{\"stageId\":" + stageId + ",\"name\":\"" + name + "\"}").andExpect(status().isCreated())).get("id").asLong();
    }

    private void score(long sessionId, String entrant, String slot, long value) throws Exception {
        put("/api/qualifier-sessions/" + sessionId + "/scores/" + entrants.get(entrant) + "/" + slots.get(slot), referee,
                "{\"score\":" + value + ",\"accuracy\":98.5,\"maxCombo\":700,\"mods\":\"NM\"}").andExpect(status().isOk());
    }

    private void enterDataset() throws Exception {
        long s1 = session("Lobby 1");
        score(s1, "A", "NM1", 1000);
        score(s1, "A", "HD1", 10);
        score(s1, "B", "NM1", 400);
        score(s1, "B", "HD1", 500);
        score(s1, "C", "NM1", 300);
        score(s1, "C", "HD1", 400);
        score(s1, "C", "TB", 999_999); // TB never counts toward seeding
        long s2 = session("Lobby 2 (retry)");
        score(s2, "B", "NM1", 350); // lower than lobby 1: best score per slot wins
        long s3 = session("Lobby 3 (voided)");
        score(s3, "C", "NM1", 5_000_000);
        patch("/api/qualifier-sessions/" + s3, referee, "{\"status\":\"VOID\"}").andExpect(status().isOk());
    }

    private List<String> order(JsonNode seeding) {
        List<String> names = new ArrayList<>();
        Map<Long, String> byId = new HashMap<>();
        entrants.forEach((k, v) -> byId.put(v, k));
        for (JsonNode row : seeding.get("standings")) {
            names.add(byId.get(row.get("entrantId").asLong()));
        }
        return names;
    }

    @Test
    void stageAndMappoolRulesAndVisibility() throws Exception {
        host = login(450L);
        String stranger = login(451L);
        String referee2 = login(452L);
        long id = createTournament(host, null);
        post("/api/tournaments/" + id + "/staff", host, "{\"osuUserId\":452,\"role\":\"REFEREE\"}").andExpect(status().isCreated());
        setStatus(id, host, "REGISTRATION");
        post("/api/tournaments/" + id + "/stages", referee2, "{\"name\":\"Q\",\"type\":\"QUALIFIERS\"}").andExpect(status().isForbidden());
        JsonNode stage = body(post("/api/tournaments/" + id + "/stages", host, "{\"name\":\"Round of 16\",\"type\":\"RO16\"}")
                .andExpect(status().isCreated()));
        post("/api/tournaments/" + id + "/stages", host, "{\"name\":\"Dup\",\"type\":\"RO16\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STAGE_TYPE_EXISTS"));
        post("/api/tournaments/" + id + "/stages", host, "{\"name\":\"Bad\",\"type\":\"RO12\"}").andExpect(status().isBadRequest());
        long pool = stage.at("/mappool/id").asLong();
        long sId = stage.get("id").asLong();

        post("/api/mappools/" + pool + "/slots", host, slotJson("DT", 2, 77)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.label").value("DT2"));
        post("/api/mappools/" + pool + "/slots", host, slotJson("DT", 2, 78)).andExpect(status().isConflict());
        post("/api/mappools/" + pool + "/slots", host, slotJson("TB", 1, 79)).andExpect(status().isCreated());
        post("/api/mappools/" + pool + "/slots", host, slotJson("TB", 2, 80)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TB_SLOT_EXISTS"));
        post("/api/mappools/" + pool + "/slots", host, slotJson("NM", 0, 81)).andExpect(status().isBadRequest());
        post("/api/mappools/" + pool + "/slots", host, slotJson("EZ", 1, 82)).andExpect(status().isBadRequest());
        // Without artist/title/version the server needs osu! API credentials, which tests don't configure.
        post("/api/mappools/" + pool + "/slots", host, "{\"category\":\"NM\",\"orderIndex\":1,\"beatmapId\":83}")
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("OSU_API_NOT_CONFIGURED"));
        get("/api/osu/beatmaps/83", null).andExpect(status().isUnauthorized());
        get("/api/osu/beatmaps/83", host).andExpect(status().isServiceUnavailable());
        get("/api/osu/beatmaps/0", host).andExpect(status().isBadRequest());

        // Unpublished pools are private to HOST/ADMIN/MAPPOOLER — the referee and the public get 403.
        get("/api/stages/" + sId + "/mappool", null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MAPPOOL_UNPUBLISHED"));
        get("/api/stages/" + sId + "/mappool", stranger).andExpect(status().isForbidden());
        get("/api/stages/" + sId + "/mappool", referee2).andExpect(status().isForbidden());
        get("/api/mappools/" + pool, referee2).andExpect(status().isForbidden());
        get("/api/stages/" + sId + "/mappool", host).andExpect(status().isOk()).andExpect(jsonPath("$.slots.length()").value(2));
        // The stage list itself is public but reveals only the publication flag.
        get("/api/tournaments/" + id + "/stages", null).andExpect(jsonPath("$[0].mappool.published").value(false));

        post("/api/mappools/" + pool + "/publish", stranger, null).andExpect(status().isForbidden());
        post("/api/mappools/" + pool + "/publish", host, null).andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true));
        JsonNode published = body(get("/api/stages/" + sId + "/mappool", null).andExpect(status().isOk()));
        assertThat(published.get("slots").get(0).get("label").asText()).isEqualTo("DT2");
        assertThat(published.get("slots").get(1).get("label").asText()).isEqualTo("TB");
        post("/api/mappools/" + pool + "/unpublish", host, null).andExpect(status().isOk());
        get("/api/stages/" + sId + "/mappool", null).andExpect(status().isForbidden());

        long slotId = published.get("slots").get(0).get("id").asLong();
        put("/api/mappool-slots/" + slotId, host, slotJson("HR", 1, 77)).andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("HR1"));
        delete("/api/mappool-slots/" + slotId, host).andExpect(status().isNoContent());
        delete("/api/stages/" + sId, host).andExpect(status().isNoContent());
        get("/api/tournaments/" + id + "/stages", null).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void qualifierSessionsStateMachineAndPermissions() throws Exception {
        setUpQualifiers();
        post("/api/tournaments/" + tournamentId + "/qualifier-sessions", mappooler,
                "{\"stageId\":" + stageId + ",\"name\":\"X\"}").andExpect(status().isForbidden());
        post("/api/tournaments/" + tournamentId + "/qualifier-sessions", referee,
                "{\"stageId\":" + stageId + ",\"name\":\"X\",\"mpLink\":\"https://example.com/123\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_MP_LINK"));
        JsonNode created = body(post("/api/tournaments/" + tournamentId + "/qualifier-sessions", referee,
                "{\"stageId\":" + stageId + ",\"name\":\"Lobby\",\"mpLink\":\"https://osu.ppy.sh/mp/112233\"}")
                .andExpect(status().isCreated()));
        long sid = created.get("id").asLong();
        assertThat(created.get("mpLink").asText()).isEqualTo("https://osu.ppy.sh/community/matches/112233");
        assertThat(created.get("mpMatchId").asLong()).isEqualTo(112233L);
        get("/api/tournaments/" + tournamentId + "/qualifier-sessions", null).andExpect(jsonPath("$.length()").value(1));

        patch("/api/qualifier-sessions/" + sid, referee, "{\"status\":\"COMPLETED\"}").andExpect(status().isConflict());
        patch("/api/qualifier-sessions/" + sid, referee, "{\"status\":\"LIVE\"}").andExpect(status().isOk());
        patch("/api/qualifier-sessions/" + sid, referee, "{\"status\":\"COMPLETED\"}").andExpect(status().isOk());
        patch("/api/qualifier-sessions/" + sid, referee, "{\"status\":\"LIVE\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));

        // Score entry validation.
        String base = "/api/qualifier-sessions/" + sid + "/scores/" + entrants.get("A") + "/";
        put(base + slots.get("NM1"), referee, "{\"score\":-1}").andExpect(status().isBadRequest());
        put(base + slots.get("NM1"), referee, "{\"score\":100,\"accuracy\":101}").andExpect(status().isBadRequest());
        put(base + slots.get("NM1"), referee, "{\"score\":\"100\"}").andExpect(status().isBadRequest());
        put(base + slots.get("NM1"), login(499L), "{\"score\":100}").andExpect(status().isForbidden());
        put(base + slots.get("NM1"), referee, "{\"score\":123456}").andExpect(status().isOk())
                .andExpect(jsonPath("$.slotLabel").value("NM1")).andExpect(jsonPath("$.source").value("MANUAL"));
        put(base + slots.get("NM1"), referee, "{\"score\":223456}").andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(223456));
        get("/api/qualifier-sessions/" + sid + "/detail", referee).andExpect(status().isOk())
                .andExpect(jsonPath("$.scores.length()").value(1))
                .andExpect(jsonPath("$.entrants.length()").value(3))
                .andExpect(jsonPath("$.slots.length()").value(3));
        get("/api/qualifier-sessions/" + sid + "/detail", null).andExpect(status().isUnauthorized());
        delete(base + slots.get("NM1"), referee).andExpect(status().isNoContent());
        delete(base + slots.get("NM1"), referee).andExpect(status().isNotFound());

        // Importing needs osu! API credentials (not configured in tests).
        post("/api/qualifier-sessions/" + sid + "/import", referee, "{\"mpLink\":\"112233\"}")
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("OSU_API_NOT_CONFIGURED"));

        // VOID is terminal and blocks score entry.
        patch("/api/qualifier-sessions/" + sid, referee, "{\"status\":\"VOID\"}").andExpect(status().isOk());
        put(base + slots.get("NM1"), referee, "{\"score\":1}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SESSION_VOID"));
    }

    @Test
    void seedingFormulasRankEntrantsAsSpecified() throws Exception {
        setUpQualifiers();
        enterDataset();

        JsonNode total = body(get("/api/tournaments/" + tournamentId + "/seeding?method=TOTAL_SCORE", null).andExpect(status().isOk()));
        assertThat(order(total)).containsExactly("A", "B", "C");
        assertThat(total.get("slots").findValuesAsText("label")).containsExactly("NM1", "HD1"); // TB excluded
        assertThat(total.get("standings").get(0).get("totalScore").asLong()).isEqualTo(1010);
        assertThat(total.get("standings").get(1).get("totalScore").asLong()).isEqualTo(900);  // best NM1 400, not 350
        assertThat(total.get("standings").get(2).get("totalScore").asLong()).isEqualTo(700);  // VOID 5,000,000 ignored
        assertThat(total.get("generated").asBoolean()).isFalse();

        JsonNode avgRank = body(get("/api/tournaments/" + tournamentId + "/seeding?method=AVG_RANK", null));
        assertThat(order(avgRank)).containsExactly("B", "A", "C");
        assertThat(avgRank.get("standings").get(0).get("averageRank").asDouble()).isEqualTo(1.5);
        assertThat(avgRank.get("standings").get(1).get("averageRank").asDouble()).isEqualTo(2.0);
        assertThat(avgRank.get("standings").get(2).get("averageRank").asDouble()).isEqualTo(2.5);

        JsonNode z = body(get("/api/tournaments/" + tournamentId + "/seeding", null));
        assertThat(z.get("method").asText()).isEqualTo("Z_SCORE"); // tournament default
        assertThat(order(z)).containsExactly("B", "A", "C");
        assertThat(z.get("standings").get(0).get("averageZ").asDouble()).isCloseTo(0.1956, within(0.0005));
        assertThat(z.get("standings").get(1).get("averageZ").asDouble()).isCloseTo(0.0071, within(0.0005));
        assertThat(z.get("standings").get(2).get("averageZ").asDouble()).isCloseTo(-0.2027, within(0.0005));
        assertThat(z.get("standings").get(0).get("mapsPlayed").asInt()).isEqualTo(2);

        // Generating writes seeds (staff only, QUALIFIERS only).
        post("/api/tournaments/" + tournamentId + "/seeding/generate", login(498L), "{}").andExpect(status().isForbidden());
        JsonNode generated = body(post("/api/tournaments/" + tournamentId + "/seeding/generate", referee,
                "{\"method\":\"TOTAL_SCORE\"}").andExpect(status().isOk()));
        assertThat(generated.get("generated").asBoolean()).isTrue();
        JsonNode roster = body(get("/api/tournaments/" + tournamentId + "/roster", null));
        Map<Long, Integer> seeds = new HashMap<>();
        for (JsonNode e : roster.get("entrants")) {
            seeds.put(e.get("entrantId").asLong(), e.get("seed").asInt());
        }
        assertThat(seeds.get(entrants.get("A"))).isEqualTo(1);
        assertThat(seeds.get(entrants.get("B"))).isEqualTo(2);
        assertThat(seeds.get(entrants.get("C"))).isEqualTo(3);
        // Regeneration with another method rewrites seeds.
        post("/api/tournaments/" + tournamentId + "/seeding/generate", referee, null).andExpect(status().isOk());
        JsonNode reseeded = body(get("/api/tournaments/" + tournamentId + "/roster", null));
        assertThat(reseeded.get("entrants").get(0).get("entrantId").asLong()).isEqualTo(entrants.get("B"));

        setStatus(tournamentId, host, "BRACKET");
        post("/api/tournaments/" + tournamentId + "/seeding/generate", referee, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEEDING_LOCKED"));
    }

    @Test
    void seedingIsEmptyWithoutScoresAndRequiresQualifierStage() throws Exception {
        host = login(460L);
        long id = createTournament(host, null);
        setStatus(id, host, "REGISTRATION");
        get("/api/tournaments/" + id + "/seeding", null).andExpect(status().isNotFound());
        long sid = body(post("/api/tournaments/" + id + "/stages", host, "{\"name\":\"Q\",\"type\":\"QUALIFIERS\"}")).get("id").asLong();
        get("/api/tournaments/" + id + "/seeding", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.standings.length()").value(0));
        setStatus(id, host, "QUALIFIERS");
        post("/api/tournaments/" + id + "/seeding/generate", host, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.standings.length()").value(0))
                .andExpect(jsonPath("$.generated").value(false));
        long ro16 = body(post("/api/tournaments/" + id + "/stages", host, "{\"name\":\"R\",\"type\":\"RO16\"}")).get("id").asLong();
        get("/api/tournaments/" + id + "/seeding?stageId=" + ro16, null).andExpect(status().isBadRequest());
        post("/api/tournaments/" + id + "/qualifier-sessions", host, "{\"stageId\":" + ro16 + ",\"name\":\"X\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_STAGE"));
        assertThat(sid).isPositive();
    }

    @Test
    void voidingOnlySessionRequiresNewScoresBeforeRepublishing() throws Exception {
        setUpQualifiers();
        String base = "/api/tournaments/" + tournamentId;
        long sid = session("First");
        score(sid, "A", "NM1", 500);
        score(sid, "B", "NM1", 400);
        post(base + "/seeding/generate", referee, null).andExpect(jsonPath("$.generated").value(true));
        patch("/api/qualifier-sessions/" + sid, referee, Map.of("status", "VOID")).andExpect(status().isOk());
        post(base + "/seeding/generate", referee, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEEDING_EMPTY"));
        post(base + "/status", host, Map.of("status", "BRACKET")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEEDING_STALE"));
        sid = session("Replacement");
        score(sid, "A", "NM1", 100);
        score(sid, "B", "NM1", 400);
        post(base + "/seeding/generate", referee, null).andExpect(jsonPath("$.generated").value(true))
                .andExpect(jsonPath("$.stale").value(false));
        setStatus(tournamentId, host, "BRACKET");
    }

    @Test
    void scoreChangesInvalidatePublishedSeedsAndUsedSlotsKeepTheirIdentity() throws Exception {
        setUpQualifiers();
        long sid = session("Ranked");
        score(sid, "A", "NM1", 500);
        score(sid, "B", "NM1", 400);
        score(sid, "C", "NM1", 300);
        String slot = "/api/mappool-slots/" + slots.get("NM1");
        String base = "/api/tournaments/" + tournamentId;
        get(base + "/seeding", host).andExpect(jsonPath("$.stale").value(false));
        post(base + "/seeding/generate", referee, null).andExpect(jsonPath("$.generated").value(true));
        put(slot, mappooler, slotJson("NM", 1, 9900)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_IN_USE"));
        put(slot, mappooler, slotJson("TB", 1, 1001)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_IN_USE"));
        delete(slot, mappooler).andExpect(status().isConflict());
        put(slot, mappooler, slotJson("NM", 1, 1001).replace("Artist", "Updated")).andExpect(status().isOk());
        get(base + "/seeding", host).andExpect(jsonPath("$.generated").value(true));
        score(sid, "C", "NM1", 450);
        get(base + "/seeding", host).andExpect(jsonPath("$.generated").value(false))
                .andExpect(jsonPath("$.stale").value(true));
        post(base + "/status", host, Map.of("status", "BRACKET")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEEDING_STALE"));
        post(base + "/seeding/generate", referee, null).andExpect(jsonPath("$.stale").value(false));
        get(base + "/roster", host).andExpect(jsonPath("$.entrants[1].entrantId").value(entrants.get("C")));
        setStatus(tournamentId, host, "BRACKET");
        patch("/api/qualifier-sessions/" + sid, host, Map.of("status", "VOID")).andExpect(status().isConflict());
    }
}
