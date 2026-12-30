package com.college;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** מעגלים, כולל שילוב של נציג כללי ונציג לנושא. */
@Transactional
class DelegationTest extends ServerTest {

    private static final String TOPIC = "תרבות ואירועים";

    private final String tehila = uniqueName();
    private final String yanir = uniqueName();
    private final String tal = uniqueName();

    @Test
    void rejectedCycleKeepsThePreviousDelegate() throws Exception {
        Cookie a = register(tehila), b = register(yanir), c = register(tal);
        delegate(a, yanir).andExpect(status().isOk());
        delegate(b, tal).andExpect(status().isOk());
        String other = uniqueName();
        register(other);
        delegate(c, other).andExpect(status().isOk());

        delegate(c, tehila).andExpect(status().isBadRequest());
        delegate(c, tal).andExpect(status().isBadRequest());

        assertEquals(List.of(idOf(other)), delegatesOf(tal));
    }

    /** הבאג הראשון מהיומן: האצלה תקינה נחסמה בגלל נושא שבו כבר יש נציג אחר. */
    @Test
    void generalDelegateIsAllowedWhenTheTopicHasItsOwnDelegate() throws Exception {
        Cookie a = register(tehila), b = register(yanir);
        register(tal);
        delegateTopic(a, tal, TOPIC).andExpect(status().isOk());
        delegateTopic(b, tehila, TOPIC).andExpect(status().isOk());

        delegate(a, yanir).andExpect(status().isOk());
    }

    /** הבאג השני מהיומן: מחיקת הנציג לנושא החזירה את הקול לנציג הכללי ויצרה מעגל. */
    @Test
    void removingATopicDelegateCannotCreateACycle() throws Exception {
        Cookie a = register(tehila), b = register(yanir);
        register(tal);
        delegateTopic(a, tal, TOPIC);
        delegateTopic(b, tehila, TOPIC);
        delegate(a, yanir).andExpect(status().isOk());

        mvc.perform(delete("/delegate-topic").cookie(a).param("topic", TOPIC)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("מעגל")));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM topic_delegations WHERE delegator_id = ?",
                Integer.class, idOf(tehila)));

        mvc.perform(delete("/delegate-general").cookie(a)).andExpect(status().isOk());
        mvc.perform(delete("/delegate-topic").cookie(a).param("topic", TOPIC)).andExpect(status().isOk());
    }

    @Test
    void mixedCycleIsRejected() throws Exception {
        Cookie a = register(tehila), b = register(yanir);
        delegateTopic(b, tehila, TOPIC).andExpect(status().isOk());

        delegate(a, yanir).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", containsString(TOPIC)));
        delegateTopic(a, yanir, "תחבורה").andExpect(status().isOk());
        delegateTopic(a, yanir, "נושא שלא קיים").andExpect(status().isBadRequest());
    }
}
