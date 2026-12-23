package com.tourneymanager;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The quick-login endpoints exist only when the dev profile is explicitly active. */
@SpringBootTest(properties = "tourney.dev.seed-demo=false")
@AutoConfigureMockMvc
@ActiveProfiles({"test", "dev"})
@Transactional
class DevProfileAuthTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void devQuickLoginCreatesHttpOnlySession() throws Exception {
        mvc.perform(get("/api/auth/dev/accounts")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].osuUserId").value(1001));
        MockHttpServletResponse response = mvc.perform(post("/api/auth/dev/login")
                        .contentType("application/json").content("{\"osuUserId\":1004,\"username\":\"DemoReferee\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("DemoReferee"))
                .andReturn().getResponse();
        String cookie = response.getHeaders("Set-Cookie").stream().filter(c -> c.startsWith("satoken=")).findFirst().orElseThrow();
        assertThat(cookie).contains("HttpOnly").contains("SameSite=Lax");
        String token = cookie.substring("satoken=".length(), cookie.indexOf(';'));
        mvc.perform(get("/api/auth/me").header("satoken", token))
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.devAuthEnabled").value(true));
    }

    @Test
    void devLoginStillValidatesInput() throws Exception {
        mvc.perform(post("/api/auth/dev/login").contentType("application/json").content("{\"osuUserId\":0}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/auth/dev/login").contentType("application/json").content("{\"osuUserId\":\"1001\"}"))
                .andExpect(status().isBadRequest());
    }
}
