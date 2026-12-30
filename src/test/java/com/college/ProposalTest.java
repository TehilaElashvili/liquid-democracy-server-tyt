package com.college;

import com.college.models.Proposal;
import com.college.models.ProposalStatus;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** הדוגמה מהמטלה: פרסום ב-09:00, פתיחה ב-10:00 וסגירה ב-18:00. השעון מדומה. */
@Transactional
class ProposalTest extends ServerTest {

    private final String dani = uniqueName();
    private Cookie session;

    @BeforeEach
    void logIn() throws Exception {
        session = register(dani);
    }

    @Test
    void opensAndClosesExactlyOnTime() throws Exception {
        long id = publishedId(publish(session, Map.of()));

        assertStatusAt(id, NINE.plusSeconds(1800), "SCHEDULED");
        assertStatusAt(id, TEN.minusMillis(1), "SCHEDULED");
        assertStatusAt(id, TEN, "OPEN");
        assertStatusAt(id, SIX_PM.minusMillis(1), "OPEN");
        assertStatusAt(id, SIX_PM, "CLOSED");
    }

    @Test
    void statusBoundaries() {
        Proposal proposal = new Proposal(1, "t", "d", "אחר", "דני", TEN, SIX_PM, NINE,
                1, "REAL", false, false);
        assertEquals(ProposalStatus.SCHEDULED, proposal.statusAt(TEN.minusNanos(1)));
        assertEquals(ProposalStatus.OPEN, proposal.statusAt(TEN));
        assertEquals(ProposalStatus.CLOSED, proposal.statusAt(SIX_PM));
    }

    @Test
    void canOpenImmediatelyByTheServerClock() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("opensAt", null);

        publish(session, request).andExpect(status().isCreated())
                .andExpect(jsonPath("$.proposal.status").value("OPEN"))
                .andExpect(jsonPath("$.proposal.opensAt").value(NINE.toString()))
                .andExpect(jsonPath("$.proposal.authorName").value(dani));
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
            publish(session, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value(10));
        }
    }

    @Test
    void nobodyCanEditOrCloseAProposal() throws Exception {
        long id = publishedId(publish(session, Map.of()));

        for (HttpMethod method : List.of(HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE, HttpMethod.POST)) {
            mvc.perform(request(method, "/proposals/" + id).cookie(session)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isMethodNotAllowed());
        }
    }

    @Test
    void communitiesDoNotSeeEachOthersProposals() throws Exception {
        long id = publishedId(publish(session, Map.of()));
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

    private void assertStatusAt(long id, Instant time, String expected) throws Exception {
        setTime(time);
        mvc.perform(get("/proposals/" + id).cookie(session)).andExpect(jsonPath("$.proposal.status").value(expected));
    }
}
