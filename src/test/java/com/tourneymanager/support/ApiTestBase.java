package com.tourneymanager.support;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tourneymanager.user.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;


/**
 * Integration test base: real Spring context, Flyway-migrated H2 (MySQL mode), MyBatis mappers and Sa-Token.
 * Every test runs in a transaction that is rolled back afterwards.
 */
@SpringBootTest(properties = "tourney.admin-osu-ids=9000")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
public abstract class ApiTestBase {
    public static final long SUPER_ADMIN = 9000L;

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected ObjectMapper json;
    @Autowired
    protected UserService userService;

    /** Creates (or reuses) a local user and returns a Sa-Token session token for it. */
    protected String login(long osuUserId) {
        userService.ensureUser(osuUserId, "User" + osuUserId);
        return StpUtil.createLoginSession(osuUserId);
    }

    protected ResultActions get(String path, String token) throws Exception {
        return mvc.perform(withToken(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path), token));
    }

    protected ResultActions post(String path, String token, Object body) throws Exception {
        return mvc.perform(withBody(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token, body));
    }

    protected ResultActions put(String path, String token, Object body) throws Exception {
        return mvc.perform(withBody(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path), token, body));
    }

    protected ResultActions patch(String path, String token, Object body) throws Exception {
        return mvc.perform(withBody(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(path), token, body));
    }

    protected ResultActions delete(String path, String token) throws Exception {
        return mvc.perform(withToken(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(path), token));
    }

    protected String draftPick(long id, String token, long registrationId) throws Exception {
        JsonNode board = body(get("/api/tournaments/" + id + "/draft", token));
        JsonNode turn = board.get("currentTurn");
        return "{\"registrationId\":" + registrationId + ",\"sessionId\":" + board.get("sessionId")
                + ",\"pickNumber\":" + turn.get("pickNumber") + ",\"captainId\":" + turn.get("captainId") + "}";
    }

    protected String draftUndo(long id, String token) throws Exception {
        JsonNode picks = body(get("/api/tournaments/" + id + "/draft", token)).get("picks");
        return "{\"latestPickId\":" + picks.get(picks.size() - 1).get("id") + "}";
    }

    protected JsonNode body(ResultActions result) throws Exception {
        String text = result.andReturn().getResponse().getContentAsString();
        return text.isEmpty() ? json.nullNode() : json.readTree(text);
    }

    /** Creates a DRAFT tournament owned by the given token's user and returns its id. */
    protected long createTournament(String token, String extraJson) throws Exception {
        String payload = "{\"name\":\"Test Cup\",\"ruleset\":\"OSU\"" + (extraJson == null ? "" : "," + extraJson) + "}";
        return body(post("/api/tournaments", token, payload)
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()))
                .get("id").asLong();
    }

    protected void setStatus(long tournamentId, String token, String status) throws Exception {
        post("/api/tournaments/" + tournamentId + "/status", token, "{\"status\":\"" + status + "\"}")
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder builder, String token) {
        return token == null ? builder : builder.header("satoken", token);
    }

    private MockHttpServletRequestBuilder withBody(MockHttpServletRequestBuilder builder, String token, Object body)
            throws Exception {
        MockHttpServletRequestBuilder b = withToken(builder, token);
        if (body == null) {
            return b;
        }
        String text = body instanceof String s ? s : json.writeValueAsString(body);
        return b.contentType(MediaType.APPLICATION_JSON).content(text);
    }
}
