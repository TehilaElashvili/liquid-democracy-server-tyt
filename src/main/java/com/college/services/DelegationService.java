package com.college.services;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class DelegationService {

    private final JdbcTemplate jdbcTemplate;

    public DelegationService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * הגדרת נציג כללי (לכל הנושאים שאין בהם נציג ספציפי).
     * כולל בדיקת מעגלים גם עבור כלל כללי וגם עבור כל נושא קיים שבו למשתמשים יש האצלות.
     */
    @Transactional
    public void setGeneralDelegation(long delegatorId, long delegateId) {
        if (delegatorId == delegateId) {
            throw new IllegalArgumentException("לא ניתן להאציל קול לעצמך.");
        }
        requireSameCommunity(delegatorId, delegateId);

        // 1. בדיקת מעגל בהאצלה הכללית בלבד
        if (createsCycle(delegatorId, delegateId, null)) {
            throw new IllegalStateException("האצלה זו יוצרת מעגל האצלה כללי.");
        }

        // 2. בדיקת מעגל בכל נושא שבו קיימת כבר האצלה ספציפית
        List<String> activeTopics = jdbcTemplate.queryForList(
                "SELECT DISTINCT topic FROM topic_delegations",
                String.class
        );
        for (String topic : activeTopics) {
            if (createsCycle(delegatorId, delegateId, topic)) {
                throw new IllegalStateException("האצלה זו יוצרת מעגל בנושא: " + topic);
            }
        }

        jdbcTemplate.update("""
            INSERT INTO delegations (delegator_id, delegate_id, updated_at)
            VALUES (?, ?, NOW())
            ON CONFLICT (delegator_id)
            DO UPDATE SET delegate_id = EXCLUDED.delegate_id, updated_at = NOW()
        """, delegatorId, delegateId);
    }

    /**
     * הגדרת נציג לפי נושא ספציפי (עוקף את הנציג הכללי רק בנושא הזה).
     */
    @Transactional
    public void setTopicDelegation(long delegatorId, String topic, long delegateId) {
        if (delegatorId == delegateId) {
            throw new IllegalArgumentException("לא ניתן להאציל קול לעצמך.");
        }
        requireSameCommunity(delegatorId, delegateId);
        String cleanTopic = topic.trim();
        if (cleanTopic.isEmpty()) {
            throw new IllegalArgumentException("חובה לציין נושא תקין.");
        }

        if (createsCycle(delegatorId, delegateId, cleanTopic)) {
            throw new IllegalStateException("האצלה זו יוצרת מעגל בנושא: " + cleanTopic);
        }

        jdbcTemplate.update("""
            INSERT INTO topic_delegations (delegator_id, topic, delegate_id, updated_at)
            VALUES (?, ?, ?, NOW())
            ON CONFLICT (delegator_id, topic)
            DO UPDATE SET delegate_id = EXCLUDED.delegate_id, updated_at = NOW()
        """, delegatorId, cleanTopic, delegateId);
    }

    /** הנציג חייב להיות משתמש קיים מאותה קהילה, כדי שנתוני הסימולציה לא יתערבבו באמיתיים. */
    private void requireSameCommunity(long delegatorId, long delegateId) {
        Integer matches = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users a JOIN users b ON a.scope = b.scope WHERE a.id = ? AND b.id = ?",
                Integer.class, delegatorId, delegateId
        );
        if (matches == null || matches == 0) {
            throw new IllegalArgumentException("הנציג שנבחר לא נמצא בקהילה שלך.");
        }
    }

    /**
     * מחיקת האצלה כללית.
     */
    public void removeGeneralDelegation(long delegatorId) {
        jdbcTemplate.update("DELETE FROM delegations WHERE delegator_id = ?", delegatorId);
    }

    /**
     * מחיקת האצלה לפי נושא.
     */
    public void removeTopicDelegation(long delegatorId, String topic) {
        jdbcTemplate.update(
                "DELETE FROM topic_delegations WHERE delegator_id = ? AND topic = ?",
                delegatorId, topic.trim()
        );
    }

    /**
     * מוצא את הנציג האפקטיבי של משתמש בנושא מסוים:
     * אם topic לא null - בודק קודם ב-topic_delegations, ואם אין חוזר ל-delegations.
     */
    public Long getEffectiveDelegate(long userId, String topic) {
        if (topic != null && !topic.isBlank()) {
            try {
                return jdbcTemplate.queryForObject(
                        "SELECT delegate_id FROM topic_delegations WHERE delegator_id = ? AND topic = ?",
                        Long.class, userId, topic.trim()
                );
            } catch (EmptyResultDataAccessException ignored) {
                // אין נציג ספציפי לנושא - נמשיך לבדוק נציג כללי
            }
        }

        try {
            return jdbcTemplate.queryForObject(
                    "SELECT delegate_id FROM delegations WHERE delegator_id = ?",
                    Long.class, userId
            );
        } catch (EmptyResultDataAccessException ignored) {
            return null;
        }
    }

    /**
     * בדיקת מעגל: מוודא שאם delegatorId יאציל ל-newDelegateId,
     * לא נחזור ל-delegatorId בהמשך השרשרת.
     */
    public boolean createsCycle(long delegatorId, long newDelegateId, String topic) {
        Set<Long> visited = new HashSet<>();
        visited.add(delegatorId);

        Long current = newDelegateId;
        while (current != null) {
            if (visited.contains(current)) {
                return true;
            }
            visited.add(current);
            current = getEffectiveDelegate(current, topic);
        }
        return false;
    }

    /**
     * מחזיר את "המסלול של הקול שלי" עבור משתמש והצעה מסוימת:
     * בכל שלב בודק: הצבעה אישית -> נציג לנושא -> נציג כללי.
     */
       public List<Map<String, Object>> traceVotePath(long proposalId, long startUserId) {
        String topic = jdbcTemplate.queryForObject(
                "SELECT topic FROM proposals WHERE id = ?",
                String.class, proposalId
        );

        List<Map<String, Object>> path = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        Long currentUserId = startUserId;

        while (currentUserId != null && !visited.contains(currentUserId)) {
            visited.add(currentUserId);

            String displayName = jdbcTemplate.queryForObject(
                    "SELECT display_name FROM users WHERE id = ?",
                    String.class, currentUserId
            );

            Map<String, Object> step = new LinkedHashMap<>();
            step.put("userId", currentUserId);
            step.put("displayName", displayName);

            // 1. בדיקה אם המשתמש הצביע בעצמו בהצעה הזו
            List<String> directVote = jdbcTemplate.queryForList(
                    "SELECT choice FROM votes WHERE proposal_id = ? AND user_id = ?",
                    String.class, proposalId, currentUserId
            );

            if (!directVote.isEmpty()) {
                step.put("status", "DIRECT_VOTE");
                step.put("choice", directVote.get(0));
                step.put("reason", "הצביע ישירות בהצעה");
                path.add(step);
                break;
            }

            // 2. בדיקה אם יש נציג ספציפי לנושא
            Long topicDelegate = getTopicOnlyDelegate(currentUserId, topic);
            if (topicDelegate != null) {
                step.put("status", "TOPIC_DELEGATION");
                step.put("delegatedTo", topicDelegate);
                step.put("reason", "האצלה לפי נושא: " + topic);
                path.add(step);
                currentUserId = topicDelegate;
                continue;
            }

            // 3. בדיקה אם יש נציג כללי
            Long generalDelegate = getGeneralOnlyDelegate(currentUserId);
            if (generalDelegate != null) {
                step.put("status", "GENERAL_DELEGATION");
                step.put("delegatedTo", generalDelegate);
                step.put("reason", "האצלה כללית");
                path.add(step);
                currentUserId = generalDelegate;
                continue;
            }

            // אין הצבעה ואין נציג
            step.put("status", "ABSTAIN");
            step.put("reason", "לא הצביע ואין נציג מוגדר");
            path.add(step);
            break;
        }

        return path;
    }

    private Long getTopicOnlyDelegate(long userId, String topic) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT delegate_id FROM topic_delegations WHERE delegator_id = ? AND topic = ?",
                    Long.class, userId, topic
            );
        } catch (EmptyResultDataAccessException ignored) {
            return null;
        }
    }

    private Long getGeneralOnlyDelegate(long userId) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT delegate_id FROM delegations WHERE delegator_id = ?",
                    Long.class, userId
            );
        } catch (EmptyResultDataAccessException ignored) {
            return null;
        }
    }
}