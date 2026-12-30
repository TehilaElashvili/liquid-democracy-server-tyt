package com.college;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Transactional
class VotingTest extends ServerTest {

    /** התרחיש מהמטלה, דרך אותן בקשות שהאתר שולח. */
    @Test
    void fourMemberScenario() throws Exception {
        Cookie noa = loginDemo("demo_noa"), omer = loginDemo("demo_omer");
        Cookie yael = loginDemo("demo_yael"), dani = loginDemo("demo_dani");
        long id = publishedId(publish(dani, Map.of()));
        setTime(TEN);

        delegate(noa, "demo_omer").andExpect(status().isOk());
        delegate(omer, "demo_yael").andExpect(status().isOk());
        delegate(yael, "demo_noa").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("מעגל")));
        assertEquals(List.of(), delegatesOf("demo_yael"));

        vote(dani, id, "AGAINST").andExpect(status().isOk());
        assertEquals(List.of(0, 1, 3), count(dani, id));
        vote(yael, id, "FOR");
        assertEquals(List.of(3, 1, 0), count(dani, id));
        vote(omer, id, "AGAINST");
        assertEquals(List.of(1, 3, 0), count(dani, id));
        vote(noa, id, "FOR");
        assertEquals(List.of(2, 2, 0), count(dani, id));
        mvc.perform(delete("/proposals/" + id + "/vote").cookie(noa)).andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("DELEGATED"))
                .andExpect(jsonPath("$.representative").value("עומר"));
        assertEquals(List.of(1, 3, 0), count(dani, id));

        setTime(SIX_PM);
        mvc.perform(delete("/delegate-general").cookie(noa)).andExpect(status().isOk());
        assertEquals(List.of(), delegatesOf("demo_noa"));
        vote(yael, id, "AGAINST").andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value(15));
        assertEquals(List.of(1, 3, 0), count(dani, id));
        mvc.perform(get("/proposals/" + id + "/my-vote").cookie(noa))
                .andExpect(jsonPath("$.representative").value("עומר"));
    }

    @Test
    void votingIsPossibleOnlyBetweenOpeningAndClosing() throws Exception {
        Cookie dani = loginDemo("demo_dani");
        long id = publishedId(publish(dani, Map.of()));

        setTime(TEN.minusMillis(1));
        vote(dani, id, "FOR").andExpect(status().isConflict());
        setTime(TEN);
        vote(dani, id, "FOR").andExpect(status().isOk());
        setTime(SIX_PM.minusMillis(1));
        vote(dani, id, "AGAINST").andExpect(status().isOk());
        setTime(SIX_PM);
        vote(dani, id, "FOR").andExpect(status().isConflict());
        mvc.perform(delete("/proposals/" + id + "/vote").cookie(dani)).andExpect(status().isConflict());
        assertEquals(List.of(0, 1, 3), count(dani, id));
    }

    /** השרת "היה כבוי" בזמן הסגירה. שינוי הנציג הוא הפעולה הראשונה אחריה, ואסור שישפיע. */
    @Test
    void lateFinalizationStillReflectsTheClosingMoment() throws Exception {
        Cookie noa = loginDemo("demo_noa"), dani = loginDemo("demo_dani");
        long id = publishedId(publish(dani, Map.of()));
        setTime(TEN);
        delegate(noa, "demo_dani");
        vote(dani, id, "FOR");

        setTime(SIX_PM.plusSeconds(3600));
        mvc.perform(delete("/delegate-general").cookie(noa)).andExpect(status().isOk());

        assertEquals(List.of(2, 0, 2), count(dani, id));
    }

    @Test
    void whoeverJoinsAfterClosingDoesNotChangeTheResult() throws Exception {
        Cookie voter = register(uniqueName());
        long id = publishedId(publish(voter, Map.of()));
        setTime(TEN);
        vote(voter, id, "FOR");
        int members = board(voter, id).at("/tally/members").asInt();

        setTime(SIX_PM);
        Cookie late = register(uniqueName());

        assertEquals(members, board(voter, id).at("/tally/members").asInt());
        mvc.perform(get("/proposals/" + id + "/my-vote").cookie(late))
                .andExpect(jsonPath("$.source").value("NOT_ELIGIBLE"));
    }

    @Test
    void cannotVoteInSomeoneElsesName() throws Exception {
        String victim = uniqueName();
        register(victim);
        Cookie attacker = register(uniqueName());
        long id = publishedId(publish(attacker, Map.of()));
        setTime(TEN);

        mvc.perform(put("/proposals/" + id + "/vote").cookie(attacker).param("choice", "FOR")
                .param("userId", String.valueOf(idOf(victim)))).andExpect(status().isOk());
        mvc.perform(put("/proposals/" + id + "/vote").param("choice", "FOR")).andExpect(status().isUnauthorized());

        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM votes WHERE user_id = ?", Integer.class, idOf(victim)));
        assertEquals(1, board(attacker, id).at("/tally/totalFor").asInt());
    }

    @Test
    void otherCommunitiesCannotSeeOrVote() throws Exception {
        long id = publishedId(publish(register(uniqueName()), Map.of()));
        setTime(TEN);
        Cookie outsider = loginDemo("demo_noa");
        vote(outsider, id, "FOR").andExpect(status().isNotFound());
        for (String path : List.of("board", "my-vote", "live")) {
            mvc.perform(get("/proposals/" + id + "/" + path).cookie(outsider)).andExpect(status().isNotFound());
        }
    }

    @Test
    void realCommunityLogDoesNotRevealWhoVotedForWhat() throws Exception {
        String name = uniqueName();
        Cookie voter = register(name);
        long id = publishedId(publish(voter, Map.of()));
        setTime(TEN);
        vote(voter, id, "FOR");
        vote(voter, id, "FOR"); // לחיצה כפולה לא יוצרת אירוע נוסף

        JsonNode events = board(voter, id).get("events");
        assertEquals(1, events.size());
        assertTrue(events.get(0).get("actorName").isNull());
        assertTrue(events.get(0).get("choice").isNull());
        assertFalse(events.toString().contains(name));
    }

    @Test
    void explainsWhyMyVoteIsNotCounted() throws Exception {
        String last = uniqueName();
        Cookie noa = register(uniqueName());
        register(last);
        long id = publishedId(publish(noa, Map.of()));
        setTime(TEN);

        mvc.perform(get("/proposals/" + id + "/my-vote").cookie(noa)).andExpect(jsonPath("$.source").value("NONE"))
                .andExpect(jsonPath("$.message", containsString("אין לך נציג")));
        delegate(noa, last);
        mvc.perform(get("/proposals/" + id + "/my-vote").cookie(noa)).andExpect(jsonPath("$.source").value("NONE"))
                .andExpect(jsonPath("$.message", containsString(last)));
    }
}
