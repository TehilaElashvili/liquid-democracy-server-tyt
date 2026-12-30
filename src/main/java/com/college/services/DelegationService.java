package com.college.services;

import com.college.models.*;
import com.college.utils.DbUtils;
import com.college.utils.Definitions;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class DelegationService {

    private final JdbcTemplate jdbcTemplate;
    private final DbUtils dbUtils;
    private final TallyService tallyService;

    public DelegationService(JdbcTemplate jdbcTemplate, DbUtils dbUtils, TallyService tallyService) {
        this.jdbcTemplate = jdbcTemplate;
        this.dbUtils = dbUtils;
        this.tallyService = tallyService;
    }

    /**
     * הגדרת נציג כללי (לכל הנושאים שאין בהם נציג ספציפי).
     */
    @Transactional
    public void setGeneralDelegation(long delegatorId, long delegateId) {
        change(delegatorId, null, delegateId, () -> {
            if (createsCycle(delegatorId, delegateId, null)) {
                throw new IllegalStateException(cycleMessage(delegateId));
            }
            // מדלגים על נושאים שבהם כבר יש למאציל נציג ספציפי, כי הנציג הכללי לא בשימוש שם.
            List<String> affectedTopics = jdbcTemplate.queryForList("""
                SELECT DISTINCT topic FROM topic_delegations
                WHERE topic NOT IN (SELECT topic FROM topic_delegations WHERE delegator_id = ?)
            """, String.class, delegatorId);
            for (String topic : affectedTopics) {
                if (createsCycle(delegatorId, delegateId, topic)) {
                    throw new IllegalStateException(cycleMessage(delegateId) + " הבעיה היא בנושא: " + topic + ".");
                }
            }
            jdbcTemplate.update("""
                INSERT INTO delegations (delegator_id, delegate_id, updated_at)
                VALUES (?, ?, NOW())
                ON CONFLICT (delegator_id)
                DO UPDATE SET delegate_id = EXCLUDED.delegate_id, updated_at = NOW()
            """, delegatorId, delegateId);
        });
    }

    /**
     * הגדרת נציג לפי נושא ספציפי (עוקף את הנציג הכללי רק בנושא הזה).
     */
    @Transactional
    public void setTopicDelegation(long delegatorId, String topic, long delegateId) {
        String cleanTopic = topic.trim();
        if (!Definitions.TOPICS.contains(cleanTopic)) {
            throw new IllegalArgumentException("יש לבחור נושא מהרשימה.");
        }
        change(delegatorId, cleanTopic, delegateId, () -> {
            if (createsCycle(delegatorId, delegateId, cleanTopic)) {
                throw new IllegalStateException(cycleMessage(delegateId) + " הבעיה היא בנושא: " + cleanTopic + ".");
            }
            jdbcTemplate.update("""
                INSERT INTO topic_delegations (delegator_id, topic, delegate_id, updated_at)
                VALUES (?, ?, ?, NOW())
                ON CONFLICT (delegator_id, topic)
                DO UPDATE SET delegate_id = EXCLUDED.delegate_id, updated_at = NOW()
            """, delegatorId, cleanTopic, delegateId);
        });
    }

    /**
     * מחיקת האצלה כללית. מחיקה רק מקצרת שרשראות, ולכן היא לא יכולה ליצור מעגל.
     */
    @Transactional
    public void removeGeneralDelegation(long delegatorId) {
        change(delegatorId, null, null, () ->
                jdbcTemplate.update("DELETE FROM delegations WHERE delegator_id = ?", delegatorId));
    }

    /**
     * מחיקת האצלה לפי נושא. אחריה חוזרים לנציג הכללי, וזה עלול לסגור מעגל.
     */
    @Transactional
    public void removeTopicDelegation(long delegatorId, String topic) {
        String cleanTopic = topic.trim();
        change(delegatorId, cleanTopic, null, () -> {
            Long general = getGeneralOnlyDelegate(delegatorId);
            if (general != null && createsCycle(delegatorId, general, cleanTopic)) {
                throw new IllegalStateException("אי אפשר להסיר את הנציג לנושא " + cleanTopic
                        + ": הקול יחזור לנציג הכללי וייווצר מעגל. אפשר לבחור נציג אחר לנושא או להחליף את הנציג הכללי.");
            }
            jdbcTemplate.update("DELETE FROM topic_delegations WHERE delegator_id = ? AND topic = ?",
                    delegatorId, cleanTopic);
        });
    }

    /** נועל, בודק ומעדכן, ואז רושם אירוע בכל הצעה פתוחה שהספירה בה השתנתה. */
    private void change(long delegatorId, String topic, Long delegateId, Runnable checkAndUpdate) {
        AppUser delegator = dbUtils.findUser(delegatorId)
                .orElseThrow(() -> new IllegalArgumentException("המשתמש לא נמצא."));
        tallyService.lockCommunity(delegator.scope());
        if (delegateId != null) {
            if (delegateId == delegatorId) {
                throw new IllegalArgumentException("לא ניתן להאציל קול לעצמך.");
            }
            requireSameCommunity(delegatorId, delegateId);
        }
        Map<Proposal, Map<Long, Resolution>> before = new LinkedHashMap<>();
        for (Proposal proposal : tallyService.openProposals(delegator.scope())) {
            if (topic == null || topic.equals(proposal.topic())) {
                before.put(proposal, tallyService.resolve(proposal));
            }
        }

        checkAndUpdate.run();

        String name = TallyService.nameFor(delegator);
        boolean showNames = !delegator.scope().equals(DbUtils.REAL);
        String action = delegateId == null ? "ביטול הנציג של " + name + ". "
                : "בחירת נציג על ידי " + name
                  + (showNames ? ": " + dbUtils.findDisplayName(delegateId) : "") + ". ";
        before.forEach((proposal, old) -> {
            Map<Long, Resolution> now = tallyService.resolve(proposal);
            int affected = TallyService.countAffected(old, now);
            if (affected > 0) {
                tallyService.record(proposal, delegatorId,
                        delegateId == null ? EventType.DELEGATION_REMOVED : EventType.DELEGATED, null, affected,
                        action + TallyService.describeInfluence(affected, true), old, now);
            }
        });
    }

    private String cycleMessage(long delegateId) {
        return "אי אפשר לבחור ב" + dbUtils.findDisplayName(delegateId)
                + ": השרשרת תחזור אליך וייווצר מעגל. הנציג הקודם נשאר.";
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

    /** הנציג הכללי של המשתמש, אם יש. */
    public Optional<AppUser> findGeneralDelegate(long userId) {
        return Optional.ofNullable(getGeneralOnlyDelegate(userId)).flatMap(dbUtils::findUser);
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