package com.college;

import com.college.services.SimulationService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class SimulationTest extends ServerTest {

    @Autowired
    private SimulationService simulationService;

    @Test
    void automaticFourMemberScenarioMatchesTheExpectedTable() throws Exception {
        Cookie viewer = register(uniqueName());
        long id = publishedId(mvc.perform(post("/simulations/four-members").cookie(viewer)));
        mvc.perform(post("/simulations/four-members").cookie(viewer)).andExpect(status().isConflict());

        for (int second = 1; second <= 60; second++) {
            setTime(NINE.plusSeconds(second));
            simulationService.runDueActions();
        }

        List<JsonNode> checked = new ArrayList<>();
        board(viewer, id).get("events").forEach(event -> {
            if (!event.get("expected").isNull()) checked.add(event);
        });
        assertEquals(10, checked.size());
        for (JsonNode event : checked) {
            assertEquals(event.get("expected").asText(), event.get("totalFor").asInt() + ","
                    + event.get("totalAgainst").asInt() + "," + event.get("uncounted").asInt(), event.toString());
        }
        assertEquals(2, checked.stream().filter(event -> event.get("type").asText().equals("REJECTED")).count());
        assertEquals(List.of(1, 3, 0), count(viewer, id));
        publishedId(mvc.perform(post("/simulations/four-members").cookie(viewer)));
    }

    /** מריץ סימולציה שלמה, ואחרי כל כמה שניות סופר מחדש ב-SQL בדרך שונה מזו של הלוח. */
    @Test
    void thousandMemberSimulationIsCountedCorrectly() throws Exception {
        Cookie viewer = register(uniqueName());
        long id = publishedId(start(viewer));
        int members = board(viewer, id).at("/tally/members").asInt();
        assertEquals(1000, members);

        for (int second = 5; second < 120; second += 5) {
            setTime(NINE.plusSeconds(second));
            simulationService.runDueActions();
            assertEquals(recount(id), count(viewer, id), "second " + second);
        }
        List<Integer> beforeClosing = count(viewer, id);
        assertTrue(beforeClosing.get(0) > 100 && beforeClosing.get(1) > 100 && beforeClosing.get(2) > 50,
                beforeClosing.toString());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM simulation_actions WHERE proposal_id = ? AND NOT is_done",
                Integer.class, id));
        int events = jdbc.queryForObject("SELECT COUNT(*) FROM vote_events WHERE proposal_id = ?", Integer.class, id);
        assertTrue(events > 150, "events " + events);
        assertTrue(jdbc.queryForObject("SELECT MAX(affected_votes_delta) FROM vote_events WHERE proposal_id = ?",
                Integer.class, id) >= 50);
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM vote_events WHERE proposal_id = ? AND event_type = 'REJECTED'", Integer.class, id));

        setTime(NINE.plus(Duration.ofMinutes(2)));
        assertEquals(beforeClosing, count(viewer, id));
        assertEquals("CLOSED", board(viewer, id).at("/proposal/status").asText());

        // הרצה חוזרת מתחילה מאפס, לא משנה את התוצאה הקודמת ולא משכפלת חברים.
        long second = publishedId(start(viewer));
        assertEquals(List.of(0, 0, 1000), count(viewer, second));
        assertEquals(beforeClosing, count(viewer, id));
    }

    @Test
    void simulationIsWatchOnlyAndSeparateFromRealVotes() throws Exception {
        Cookie viewer = register(uniqueName());
        long real = publishedId(publish(viewer, Map.of()));
        long id = publishedId(start(viewer));
        start(viewer).andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value(16));

        vote(viewer, id, "FOR").andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value(17));
        setTime(NINE.plusSeconds(100));
        simulationService.runDueActions();

        assertEquals(0, board(viewer, real).at("/tally/totalFor").asInt());
        mvc.perform(get("/proposals").cookie(viewer))
                .andExpect(jsonPath("$.proposals[?(@.id == " + id + ")].simulation").value(true));
        mvc.perform(get("/members").cookie(viewer)).andExpect(jsonPath("$.members[?(@.scope != 'REAL')]").isEmpty());
        setTime(NINE);
        sendJson(post("/login"), Map.of("username", "sim_0001", "password", "!")).andExpect(status().isUnauthorized());
    }

    private org.springframework.test.web.servlet.ResultActions start(Cookie viewer) throws Exception {
        return sendJson(post("/simulations").cookie(viewer), Map.of("title", "הסעה בערב?", "description", "סימולציה",
                "topic", "תחבורה", "minutes", 2));
    }

    private List<Integer> recount(long id) {
        return jdbc.queryForObject("""
            WITH RECURSIVE walk(member, current) AS (
                SELECT id, id FROM users WHERE scope = 'SIM_1000'
                UNION
                SELECT w.member, d.delegate_id
                FROM walk w JOIN delegations d ON d.delegator_id = w.current
                WHERE NOT EXISTS (SELECT 1 FROM votes v WHERE v.proposal_id = ? AND v.user_id = w.current)
            )
            SELECT COUNT(*) FILTER (WHERE v.choice = 'FOR'), COUNT(*) FILTER (WHERE v.choice = 'AGAINST'),
                   1000 - COUNT(v.choice)
            FROM walk w JOIN votes v ON v.proposal_id = ? AND v.user_id = w.current
        """, (row, index) -> List.of(row.getInt(1), row.getInt(2), row.getInt(3)), id, id);
    }
}
