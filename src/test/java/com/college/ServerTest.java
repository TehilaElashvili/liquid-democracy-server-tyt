package com.college;

import com.college.config.AuthInterceptor;
import com.college.utils.Definitions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** בסיס לבדיקות: סכמה נפרדת בשם tyt_test, שעון מדומה, ובלי עבודות רקע שירוצו מאחורי הגב של הבדיקה. */
@SpringBootTest(properties = {"app.schema=tyt_test", "app.jobs-enabled=false"})
@AutoConfigureMockMvc
abstract class ServerTest {

    static final Instant NINE = Instant.parse("2027-01-10T09:00:00Z");
    static final Instant TEN = Instant.parse("2027-01-10T10:00:00Z");
    static final Instant SIX_PM = Instant.parse("2027-01-10T18:00:00Z");
    static final String PASSWORD = "test-pass-" + UUID.randomUUID();

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ObjectMapper json;
    @MockitoBean
    Clock clock;

    @BeforeEach
    void startAtNine() {
        setTime(NINE);
    }

    void setTime(Instant time) {
        when(clock.instant()).thenReturn(time);
    }

    static String uniqueName() {
        return "t_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
    }

    Cookie register(String username) throws Exception {
        return session(sendJson(post("/register"),
                Map.of("username", username, "displayName", username, "password", PASSWORD)));
    }

    Cookie loginDemo(String username) throws Exception {
        return session(sendJson(post("/login"), Map.of("username", username, "password", Definitions.DEMO_PASSWORD)));
    }

    private Cookie session(ResultActions result) throws Exception {
        Cookie cookie = result.andExpect(status().isOk()).andReturn().getResponse()
                .getCookie(AuthInterceptor.SESSION_COOKIE);
        assertNotNull(cookie);
        return cookie;
    }

    ResultActions sendJson(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    /** מפרסם הצעה שנפתחת ב-10:00 ונסגרת ב-18:00. */
    ResultActions publish(Cookie session, Map<String, Object> changes) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("title", "הסעה לקמפוס", "description", "להוסיף הסעה בערב",
                "topic", "תחבורה", "opensAt", TEN.toString(), "closesAt", SIX_PM.toString()));
        body.putAll(changes);
        return sendJson(post("/proposals").cookie(session), body);
    }

    long publishedId(ResultActions result) throws Exception {
        return read(result.andExpect(status().isCreated())).at("/proposal/id").asLong();
    }

    ResultActions vote(Cookie session, long proposal, String choice) throws Exception {
        return mvc.perform(put("/proposals/" + proposal + "/vote").cookie(session).param("choice", choice));
    }

    ResultActions delegate(Cookie session, String username) throws Exception {
        return mvc.perform(post("/delegate-general").cookie(session)
                .param("delegateId", String.valueOf(idOf(username))));
    }

    ResultActions delegateTopic(Cookie session, String username, String topic) throws Exception {
        return mvc.perform(post("/delegate-topic").cookie(session)
                .param("delegateId", String.valueOf(idOf(username))).param("topic", topic));
    }

    JsonNode board(Cookie session, long proposal) throws Exception {
        return read(mvc.perform(get("/proposals/" + proposal + "/board").cookie(session)).andExpect(status().isOk()));
    }

    /** בעד, נגד וללא הצבעה. */
    List<Integer> count(Cookie session, long proposal) throws Exception {
        JsonNode tally = board(session, proposal).get("tally");
        return List.of(tally.get("totalFor").asInt(), tally.get("totalAgainst").asInt(), tally.get("uncounted").asInt());
    }

    JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    long idOf(String username) {
        Long id = jdbc.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);
        assertNotNull(id);
        return id;
    }

    List<Long> delegatesOf(String username) {
        return jdbc.queryForList("SELECT delegate_id FROM delegations WHERE delegator_id = ?", Long.class, idOf(username));
    }
}
