package com.college;

import com.college.config.AuthInterceptor;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** רץ מול PostgreSQL. כל בדיקה מתבטלת בסופה, ולכן לא נשארים משתמשי בדיקה במסד. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthTest {

    private static final String PASSWORD = "test-pass-" + UUID.randomUUID();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;

    private final String noa = uniqueName();
    private final String omer = uniqueName();

    @Test
    void registerLogsInAndStoresOnlyAHash() throws Exception {
        Cookie session = register(noa);

        mvc.perform(get("/me").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value(noa))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist());
        assertTrue(session.isHttpOnly());
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE username = ?", String.class, noa);
        assertNotNull(hash);
        assertTrue(hash.startsWith("$2"));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_sessions WHERE token_hash = ?", Integer.class, session.getValue()));
    }

    @Test
    void loginAcceptsOnlyTheRightPassword() throws Exception {
        register(noa);

        login(noa.toUpperCase(), PASSWORD).andExpect(status().isOk());
        login(noa, "wrong-password").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errorCode").value(12));
        login(omer, PASSWORD).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errorCode").value(12));
    }

    @Test
    void rejectsTakenUsernameAndInvalidInput() throws Exception {
        register(noa);

        postRegister(noa, PASSWORD).andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value(11));
        postRegister(omer, "short").andExpect(status().isBadRequest());
        postRegister("a b", PASSWORD).andExpect(status().isBadRequest());
    }

    @Test
    void logoutCancelsTheSessionOnTheServer() throws Exception {
        Cookie session = register(noa);

        mvc.perform(post("/logout").cookie(session)).andExpect(status().isOk());
        mvc.perform(get("/me").cookie(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void expiredSessionIsRejected() throws Exception {
        Cookie session = register(noa);
        jdbc.update("UPDATE user_sessions SET expires_at = NOW() WHERE user_id = ?", idOf(noa));

        mvc.perform(get("/me").cookie(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void simulatedMembersCannotLogIn() throws Exception {
        register(noa);
        jdbc.update("UPDATE users SET scope = 'SIM_1000' WHERE username = ?", noa);

        login(noa, PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void protectedPathsRequireLogin() throws Exception {
        for (String path : List.of("/delegate-general", "/delegate-topic")) {
            for (HttpMethod method : List.of(HttpMethod.POST, HttpMethod.DELETE)) {
                mvc.perform(request(method, path).param("delegateId", "1").param("topic", "x"))
                        .andExpect(status().isUnauthorized());
            }
        }
        mvc.perform(get("/trace-vote-path").param("proposalId", "1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/get-system-info")).andExpect(status().isOk());
    }

    /** נועה מנסה לקבוע נציג בשם עומר. השרת מתעלם מהמזהה שנשלח ופועל רק בשם נועה. */
    @Test
    void cannotDelegateInSomeoneElsesName() throws Exception {
        Cookie noaSession = register(noa);
        register(omer);
        String yael = uniqueName();
        register(yael);

        mvc.perform(post("/delegate-general").cookie(noaSession)
                        .param("delegatorId", String.valueOf(idOf(omer)))
                        .param("delegateId", String.valueOf(idOf(yael))))
                .andExpect(status().isOk());

        assertEquals(List.of(idOf(yael)), delegatesOf(noa));
        assertEquals(List.of(), delegatesOf(omer));
    }

    @Test
    void delegateMustBelongToTheSameCommunity() throws Exception {
        Cookie session = register(noa);
        register(omer);
        jdbc.update("UPDATE users SET scope = 'TEST_4' WHERE username = ?", omer);

        for (long delegate : new long[]{idOf(omer), -1}) {
            mvc.perform(post("/delegate-general").cookie(session).param("delegateId", String.valueOf(delegate)))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void onlyOurSiteMaySendCredentials() throws Exception {
        mvc.perform(options("/me").header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
        mvc.perform(options("/me").header("Origin", "http://evil.example")
                .header("Access-Control-Request-Method", "GET")).andExpect(status().isForbidden());
    }

    private Cookie register(String username) throws Exception {
        Cookie cookie = postRegister(username, PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getCookie(AuthInterceptor.SESSION_COOKIE);
        assertNotNull(cookie);
        return cookie;
    }

    private ResultActions postRegister(String username, String password) throws Exception {
        return mvc.perform(post("/register").contentType(MediaType.APPLICATION_JSON).content(
                "{\"username\":\"%s\",\"displayName\":\"בדיקה\",\"password\":\"%s\"}".formatted(username, password)));
    }

    private ResultActions login(String username, String password) throws Exception {
        return mvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON).content(
                "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password)));
    }

    private long idOf(String username) {
        Long id = jdbc.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);
        assertNotNull(id);
        return id;
    }

    private List<Long> delegatesOf(String username) {
        return jdbc.queryForList("SELECT delegate_id FROM delegations WHERE delegator_id = ?", Long.class, idOf(username));
    }

    private static String uniqueName() {
        return "t_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
    }
}
