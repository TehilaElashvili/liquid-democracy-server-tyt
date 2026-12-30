package com.college;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** בקשות שמגיעות יחד. כאן הנתונים נשמרים באמת בסכמת הבדיקות, ונמחקים בסוף. */
class ConcurrencyTest extends ServerTest {

    private final List<String> users = new ArrayList<>();
    private final ExecutorService threads = Executors.newFixedThreadPool(8);

    @AfterEach
    void cleanUp() {
        threads.shutdownNow();
        for (String user : users) {
            jdbc.update("DELETE FROM proposals WHERE created_by = ?", idOf(user));
        }
        users.forEach(user -> jdbc.update("DELETE FROM users WHERE username = ?", user));
    }

    @Test
    void simultaneousVotesOfOneMemberCountOnce() throws Exception {
        Cookie voter = newUser();
        long id = publishedId(publish(voter, Map.of()));
        setTime(TEN);

        List<Callable<Integer>> requests = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            String choice = i % 2 == 0 ? "FOR" : "AGAINST";
            requests.add(() -> vote(voter, id, choice).andReturn().getResponse().getStatus());
        }

        assertEquals(List.of(200), together(requests).stream().distinct().toList());
        List<Integer> count = count(voter, id);
        assertEquals(1, count.get(0) + count.get(1));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM votes WHERE proposal_id = ?", Integer.class, id));
    }

    @Test
    void simultaneousOppositeDelegationsCannotCreateACycle() throws Exception {
        Cookie first = newUser(), second = newUser();
        for (int round = 0; round < 10; round++) {
            jdbc.update("DELETE FROM delegations WHERE delegator_id IN (?, ?)", idOf(users.get(0)), idOf(users.get(1)));
            List<Integer> statuses = together(List.of(
                    () -> delegate(first, users.get(1)).andReturn().getResponse().getStatus(),
                    () -> delegate(second, users.get(0)).andReturn().getResponse().getStatus()));
            assertEquals(List.of(200, 400), statuses.stream().sorted().toList());
        }
    }

    private Cookie newUser() throws Exception {
        String name = uniqueName();
        Cookie cookie = register(name);
        users.add(name);
        return cookie;
    }

    private <T> List<T> together(List<Callable<T>> requests) throws Exception {
        CyclicBarrier start = new CyclicBarrier(Math.min(8, requests.size()));
        List<Future<T>> results = new ArrayList<>();
        for (Callable<T> request : requests) {
            results.add(threads.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return request.call();
            }));
        }
        List<T> values = new ArrayList<>();
        for (Future<T> result : results) {
            values.add(result.get(30, TimeUnit.SECONDS));
        }
        return values;
    }
}
