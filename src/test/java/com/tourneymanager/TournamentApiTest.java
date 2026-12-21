package com.tourneymanager;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:tests;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@Transactional
class TournamentApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void createsAndReadsNormalizedTournament() throws Exception {
        long id = createTournament();
        mvc.perform(get("/api/tournaments/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Spring Cup"))
                .andExpect(jsonPath("$.ruleset").value("OSU"))
                .andExpect(jsonPath("$.startDate").value("2026-12-01"))
                .andExpect(jsonPath("$.description").value("First event"))
                .andExpect(jsonPath("$.participantCount").value(0));
        mvc.perform(get("/api/tournaments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{\"name\":\"  \u3000 \u00a0\",\"ruleset\":\"OSU\"}",
            "{\"name\":\"Cup\",\"ruleset\":\"UNKNOWN\"}",
            "{\"name\":\"Cup\",\"ruleset\":0}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"startDate\":\"2026-02-30\"}",
            "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"extra\":1}", "{broken"
    })
    void rejectsInvalidTournamentWithoutWriting(String body) throws Exception {
        postJson("/api/tournaments", body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").isNotEmpty());
        mvc.perform(get("/api/tournaments")).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void rejectsExcessiveTournamentFields() throws Exception {
        postJson("/api/tournaments", json.createObjectNode().put("name", "x".repeat(121))
                .put("ruleset", "OSU").toString()).andExpect(status().isBadRequest());
        postJson("/api/tournaments", json.createObjectNode().put("name", "Cup").put("ruleset", "OSU")
                .put("description", "x".repeat(2001)).toString()).andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"123", "1.5", "true"})
    void rejectsNonTextTournamentFieldsWithoutWriting(String scalar) throws Exception {
        postJson("/api/tournaments", "{\"name\":" + scalar + ",\"ruleset\":\"OSU\"}")
                .andExpect(status().isBadRequest());
        postJson("/api/tournaments", "{\"name\":\"Cup\",\"ruleset\":\"OSU\",\"description\":" + scalar + "}")
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/tournaments")).andExpect(jsonPath("$.length()").value(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"123", "1.5", "true"})
    void rejectsNonTextUsernameWithoutWriting(String scalar) throws Exception {
        long id = createTournament();
        postJson(roster(id), "{\"osuUserId\":1,\"username\":" + scalar + "}")
                .andExpect(status().isBadRequest());
        mvc.perform(get(roster(id))).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void supportsAllModesAndOptionalDate() throws Exception {
        for (String mode : new String[]{"OSU", "TAIKO", "CATCH", "MANIA"}) {
            postJson("/api/tournaments", "{\"name\":\"Cup\",\"ruleset\":\"" + mode + "\"}")
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.ruleset").value(mode));
        }
    }

    @Test
    void rosterIsIsolatedAndDuplicateIdsAreRejected() throws Exception {
        long first = createTournament();
        long second = createTournament();
        String body = "{\"osuUserId\":124493,\"username\":\"  Player One  \"}";
        JsonNode player = response(postJson(roster(first), body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("Player One")));
        postJson(roster(first), body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").isNotEmpty());
        mvc.perform(get(roster(second))).andExpect(jsonPath("$.length()").value(0));
        postJson(roster(second), body).andExpect(status().isCreated());
        mvc.perform(delete(roster(second) + "/" + player.get("id").asLong()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/tournaments/" + first)).andExpect(jsonPath("$.participantCount").value(1));
        mvc.perform(get("/api/tournaments")).andExpect(jsonPath("$[0].participantCount").value(1));
        mvc.perform(delete(roster(first) + "/" + player.get("id").asLong()))
                .andExpect(status().isNoContent());
        mvc.perform(get(roster(first))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/tournaments/" + first)).andExpect(jsonPath("$.participantCount").value(0));
        mvc.perform(get(roster(second))).andExpect(jsonPath("$.length()").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"osuUserId\":0,\"username\":\"Player\"}",
            "{\"osuUserId\":-1,\"username\":\"Player\"}",
            "{\"osuUserId\":1.5,\"username\":\"Player\"}",
            "{\"osuUserId\":2147483648,\"username\":\"Player\"}",
            "{\"osuUserId\":1,\"username\":\" \u3000 \u00a0\"}"})
    void rejectsInvalidParticipants(String body) throws Exception {
        long id = createTournament();
        postJson(roster(id), body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").isNotEmpty());
        mvc.perform(get(roster(id))).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void rejectsExcessiveUsername() throws Exception {
        postJson(roster(createTournament()), json.createObjectNode().put("osuUserId", 1)
                .put("username", "x".repeat(33)).toString()).andExpect(status().isBadRequest());
    }

    @Test
    void missingResourcesReturnNotFound() throws Exception {
        mvc.perform(get("/api/tournaments/999999")).andExpect(status().isNotFound());
        mvc.perform(get(roster(999999))).andExpect(status().isNotFound());
        postJson(roster(999999), "{\"osuUserId\":1,\"username\":\"Player\"}")
                .andExpect(status().isNotFound());
        mvc.perform(delete(roster(createTournament()) + "/999999")).andExpect(status().isNotFound());
    }

    private long createTournament() throws Exception {
        return response(postJson("/api/tournaments", """
                {"name":"  Spring Cup  ","ruleset":"OSU","startDate":"2026-12-01","description":"First event"}
                """).andExpect(status().isCreated())).get("id").asLong();
    }

    private ResultActions postJson(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode response(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private String roster(long id) { return "/api/tournaments/" + id + "/participants"; }
}
