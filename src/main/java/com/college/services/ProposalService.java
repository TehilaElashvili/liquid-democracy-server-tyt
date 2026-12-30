package com.college.services;

import com.college.models.AppUser;
import com.college.models.Proposal;
import com.college.utils.DbUtils;
import com.college.utils.Definitions;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** פרסום וקריאה של הצעות. אין כאן בכוונה פעולה שמשנה מועדים או סוגרת הצעה ידנית. */
@Service
public class ProposalService {

    private static final int MAX_TITLE = 255;
    private static final int MAX_DESCRIPTION = 5000;

    private final DbUtils dbUtils;
    private final Clock clock;

    public ProposalService(DbUtils dbUtils, Clock clock) {
        this.dbUtils = dbUtils;
        this.clock = clock;
    }

    /** opensAt ריק פירושו פתיחה מיידית לפי שעון השרת. */
    public Proposal publish(AppUser author, String title, String description, String topic,
                            Instant opensAt, Instant closesAt) {
        return publish(author, title, description, topic, opensAt, closesAt, author.scope(), false);
    }

    Proposal publish(AppUser author, String title, String description, String topic,
                     Instant opensAt, Instant closesAt, String scope, boolean simulation) {
        String cleanTitle = requireText(title, MAX_TITLE, "כותרת");
        String cleanDescription = requireText(description, MAX_DESCRIPTION, "הסבר");
        if (topic == null || !Definitions.TOPICS.contains(topic)) {
            throw new IllegalArgumentException("יש לבחור נושא מהרשימה.");
        }
        Instant now = clock.instant();
        Instant opening = opensAt == null ? now : opensAt;
        if (opening.isBefore(now)) {
            throw new IllegalArgumentException("מועד הפתיחה כבר עבר. אפשר לבחור מועד עתידי או פתיחה מיידית.");
        }
        if (closesAt == null || !closesAt.isAfter(opening)) {
            throw new IllegalArgumentException("מועד הסיום צריך להיות אחרי מועד הפתיחה.");
        }
        return dbUtils.insertProposal(author.id(), cleanTitle, cleanDescription, topic, opening, closesAt,
                scope, simulation);
    }

    /** ההצעות בקהילה של המשתמש, וגם הסימולציות שכולם רשאים לצפות בהן. */
    public List<Proposal> findAll(AppUser viewer) {
        return dbUtils.findVisibleProposals(viewer.scope());
    }

    /** מחזיר ריק גם כשההצעה קיימת אבל שייכת לקהילה אחרת. */
    public Optional<Proposal> find(AppUser viewer, long proposalId) {
        return dbUtils.findProposal(proposalId)
                .filter(proposal -> proposal.simulation() || proposal.scope().equals(viewer.scope()));
    }

    private static String requireText(String value, int maxLength, String fieldName) {
        String clean = value == null ? "" : value.trim();
        if (clean.isEmpty() || clean.length() > maxLength) {
            throw new IllegalArgumentException("יש להזין " + fieldName + ", עד " + maxLength + " תווים.");
        }
        return clean;
    }
}
