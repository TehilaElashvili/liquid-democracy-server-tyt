package com.college;

import com.college.config.AuthInterceptor;
import com.college.models.Proposal;
import com.college.models.ProposalStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** הדוגמה מהמטלה: פרסום ב-09:00, פתיחה ב-10:00 וסגירה ב-18:00. השעון מדומה. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProposalTest {

    private static final Instant NINE = Instant.parse("2027-01-10T09:00:00Z");
    private static final Instant TEN = Instant.parse("2027-01-10T10:00:00Z");
    private static final Instant SIX_PM = Instant.parse("2027-01-10T18:00:00Z");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @MockitoBean
    private Clock clock;

    private final String dani = "t_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
    private Cookie session;

    @BeforeEach
    void logIn() throws Exception {
        when(clock.instant()).thenReturn(NINE);
        session = mvc.perform(post("/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", dani, "displayName", "דני",
                                "password", "test-" + UUID.randomUUID()))))
                .andReturn().getResponse().getCookie(AuthInterceptor.SESSION_COOKIE);
    }

    @Test
    void opensAndClosesExactlyOnTime() throws Exception {
        long id = publishedId(publish(Map.of()));

        assertStatusAt(id, NINE.plusSeconds(1800), "SCHEDULED");
        assertStatusAt(id, TEN.minusMillis(1), "SCHEDULED");
        assertStatusAt(id, TEN, "OPEN");
        assertStatusAt(id, SIX_PM.minusMillis(1), "OPEN");
        assertStatusAt(id, SIX_PM, "CLOSED");
    }

    @Test
    void statusBoundaries() {
        Proposal proposal = new Proposal(1, "t", "d", "אחר", "דני", TEN, SIX_PM, NINE);
        assertEquals(ProposalStatus.SCHEDULED, proposal.statusAt(TEN.minusNanos(1)));
        assertEquals(ProposalStatus.OPEN, proposal.statusAt(TEN));
        assertEquals(ProposalStatus.CLOSED, proposal.statusAt(SIX_PM));
    }

    @Test
    void canOpenImmediatelyByTheServerClock() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("opensAt", null);

        publish(request).andExpect(status().isCreated())
                .andExpect(jsonPath("$.proposal.status").value("OPEN"))
                .andExpect(jsonPath("$.proposal.opensAt").value(NINE.toString()))
                .andExpect(jsonPath("$.proposal.authorName").value("דני"));
    }

    @Test
    void rejectsInvalidTimesAndText() throws Exception {
        for (Map<String, Object> bad : List.<Map<String, Object>>of(
                Map.of("closesAt", TEN.toString()),
                Map.of("closesAt", NINE.toString()),
                Map.of("opensAt", NINE.minusSeconds(1).toString()),
                Map.of("title", "  "),
                Map.of("description", ""),
                Map.of("topic", "נושא שלא קיים"))) {
            publish(bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value(10));
        }
    }

    @Test
    void nobodyCanEditOrCloseAProposal() throws Exception {
        long id = publishedId(publish(Map.of()));

        for (HttpMethod method : List.of(HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE, HttpMethod.POST)) {
            mvc.perform(request(method, "/proposals/" + id).cookie(session)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isMethodNotAllowed());
        }
    }

    @Test
    void communitiesDoNotSeeEachOthersProposals() throws Exception {
        long id = publishedId(publish(Map.of()));
        mvc.perform(get("/proposals").cookie(session)).andExpect(jsonPath("$.proposals[*].id", hasItem((int) id)));

        jdbc.update("UPDATE users SET scope = 'TEST_4' WHERE username = ?", dani);

        mvc.perform(get("/proposals").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.proposals[*].id", not(hasItem((int) id))));
        mvc.perform(get("/proposals/" + id).cookie(session)).andExpect(status().isNotFound());
    }

    @Test
    void requiresLogin() throws Exception {
        mvc.perform(get("/proposals")).andExpect(status().isUnauthorized());
        mvc.perform(post("/proposals").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions publish(Map<String, Object> changes) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("title", "הסעה לקמפוס", "description", "להוסיף הסעה בערב",
                "topic", "תחבורה", "opensAt", TEN.toString(), "closesAt", SIX_PM.toString()));
        body.putAll(changes);
        return mvc.perform(post("/proposals").cookie(session)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private long publishedId(ResultActions result) throws Exception {
        return json.readTree(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .at("/proposal/id").asLong();
    }

    private void assertStatusAt(long id, Instant time, String expected) throws Exception {
        when(clock.instant()).thenReturn(time);
        mvc.perform(get("/proposals/" + id).cookie(session)).andExpect(jsonPath("$.proposal.status").value(expected));
    }
}
