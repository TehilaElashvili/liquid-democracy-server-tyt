package com.college.utils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class DbUtils implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(DbUtils.class);
    private final JdbcTemplate jdbcTemplate;

    public DbUtils(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
       jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS \"" + Definitions.TEAM_NAME + "\"");
        if (!isTeamSchemaActive()) {
            throw new IllegalStateException("Cannot use the team schema. Check PostgreSQL permissions.");
        }
        createTables();
        LOGGER.info("Team schema is ready: {}", Definitions.TEAM_NAME);
    }

    private void createTables() {
        // 1. טבלת חברי הקהילה (אמיתיים, סימולציה 1000, ותרחיש 4 החברים)
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS users (
                id BIGSERIAL PRIMARY KEY,
                username VARCHAR(100) NOT NULL UNIQUE,
                display_name VARCHAR(150) NOT NULL,
                password_hash VARCHAR(255) NOT NULL,
                scope VARCHAR(20) NOT NULL DEFAULT 'REAL'
                    CHECK (scope IN ('REAL', 'SIM_1000', 'TEST_4')),
                is_simulated BOOLEAN NOT NULL DEFAULT FALSE,
                created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
            )
        """);

        // 2. טבלת הצעות (עם מועדי פתיחה וסגירה נעולים לפי שעון השרת)
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS proposals (
                id BIGSERIAL PRIMARY KEY,
                title VARCHAR(255) NOT NULL,
                description TEXT NOT NULL,
                topic VARCHAR(100) NOT NULL,
                created_by BIGINT NOT NULL REFERENCES users(id),
                opens_at TIMESTAMPTZ NOT NULL,
                closes_at TIMESTAMPTZ NOT NULL,
                scope VARCHAR(20) NOT NULL DEFAULT 'REAL'
                    CHECK (scope IN ('REAL', 'SIM_1000', 'TEST_4')),
                is_simulation BOOLEAN NOT NULL DEFAULT FALSE,
                is_finalized BOOLEAN NOT NULL DEFAULT FALSE,
                created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                CHECK (closes_at > opens_at)
            )
        """);

        // 3. טבלת האצלה כללית (לכל חבר נציג אחד לכל היותר, לא יכול להאציל לעצמו)
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS delegations (
                delegator_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
                delegate_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                CHECK (delegator_id <> delegate_id)
            )
        """);

        // 4. טבלת הצבעות אישיות (קול אחד לכל משתמש בכל הצעה)
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS votes (
                proposal_id BIGINT NOT NULL REFERENCES proposals(id) ON DELETE CASCADE,
                user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                choice VARCHAR(10) NOT NULL CHECK (choice IN ('FOR', 'AGAINST')),
                updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                PRIMARY KEY (proposal_id, user_id)
            )
        """);

        // 5. צילום מצב סופי של הצעה סגורה (כדי ששינוי נציג אחרי הסגירה לא ישפיע)
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS proposal_snapshots (
                proposal_id BIGINT NOT NULL REFERENCES proposals(id) ON DELETE CASCADE,
                user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                effective_choice VARCHAR(15) NOT NULL
                    CHECK (effective_choice IN ('FOR', 'AGAINST', 'ABSTAIN')),
                source_type VARCHAR(15) NOT NULL
                    CHECK (source_type IN ('DIRECT', 'DELEGATED', 'NONE')),
                resolved_by_user_id BIGINT REFERENCES users(id),
                PRIMARY KEY (proposal_id, user_id)
            )
        """);

        // 6. יומן אירועים ללוח החי ולסימולציה
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS vote_events (
                id BIGSERIAL PRIMARY KEY,
                proposal_id BIGINT NOT NULL REFERENCES proposals(id) ON DELETE CASCADE,
                actor_user_id BIGINT NOT NULL REFERENCES users(id),
                event_type VARCHAR(30) NOT NULL,
                choice VARCHAR(15),
                affected_votes_delta INTEGER NOT NULL DEFAULT 0,
                description TEXT NOT NULL,
                created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
            )
        """);

        // 7. טבלת האצלה לפי נושא
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS topic_delegations (
                delegator_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                topic VARCHAR(100) NOT NULL,
                delegate_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                PRIMARY KEY (delegator_id, topic),
                CHECK (delegator_id <> delegate_id)
            )
        """);

        // אינדקסים לביצועים מהירים בסימולציה של 1,000+ חברים
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_users_scope ON users(scope)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_proposals_scope ON proposals(scope)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_delegations_delegate ON delegations(delegate_id)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_topic_delegations_delegate ON topic_delegations(delegate_id)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_votes_proposal ON votes(proposal_id)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_events_proposal ON vote_events(proposal_id, id)");
    }

    public boolean isTeamSchemaActive() {
        String schema = jdbcTemplate.queryForObject("SELECT current_schema()", String.class);
        return Definitions.TEAM_NAME.equals(schema);
    }
}