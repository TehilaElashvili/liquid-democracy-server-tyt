package com.college;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** מה שיקרה במחשב של המרצה: הסכמה לא קיימת, השרת עולה, ואחר כך מופעל שוב. */
class CleanStartTest {

    @Test
    void createsEverythingOnceFromAnEmptyDatabase() {
        String schema = "tyt_clean_" + UUID.randomUUID().toString().substring(0, 8);
        try {
            assertEquals(1004, startAndCountUsers(schema));
            assertEquals(1004, startAndCountUsers(schema));
        } finally {
            try (ConfigurableApplicationContext context = start("tyt_test")) {
                context.getBean(JdbcTemplate.class).execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }

    private static int startAndCountUsers(String schema) {
        try (ConfigurableApplicationContext context = start(schema)) {
            Integer count = context.getBean(JdbcTemplate.class).queryForObject("SELECT COUNT(*) FROM users", Integer.class);
            return count == null ? 0 : count;
        }
    }

    private static ConfigurableApplicationContext start(String schema) {
        return new SpringApplicationBuilder(Main.class).run(
                "--app.schema=" + schema, "--server.port=0", "--app.jobs-enabled=false");
    }
}
