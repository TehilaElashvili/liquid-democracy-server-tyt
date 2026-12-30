package com.college.services;

import com.college.models.*;
import com.college.utils.DbUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** ספירה, קביעת התוצאה הסופית ורישום אירועים. */
@Service
public class TallyService {

    private final DbUtils dbUtils;
    private final Clock clock;
    private final ApplicationEventPublisher publisher;

    public TallyService(DbUtils dbUtils, Clock clock, ApplicationEventPublisher publisher) {
        this.dbUtils = dbUtils;
        this.clock = clock;
        this.publisher = publisher;
    }

    /**
     * כל פעולה שמשנה ספירה מתחילה כאן. הנעילה מסדרת את הפעולות בקהילה בזו אחר זו.
     * לפני שמשהו משתנה סוגרים הצעות שזמנן עבר, ולכן התוצאה הסופית תמיד משקפת את רגע הסיום,
     * גם אם השרת היה כבוי באותו רגע.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockCommunity(String scope) {
        dbUtils.lockCommunity(scope);
        for (Proposal proposal : dbUtils.findDueProposals(scope, clock.instant())) {
            Map<Long, Resolution> result = resolve(proposal);
            dbUtils.insertSnapshots(proposal.id(), result);
            dbUtils.markFinalized(proposal.id());
            record(proposal, proposal.authorId(), EventType.CLOSED, null, 0,
                    "ההצבעה נסגרה והתוצאה סופית.", result, result);
        }
    }

    @Transactional
    public void finalizeDue(String scope) {
        if (!dbUtils.findDueProposals(scope, clock.instant()).isEmpty()) {
            lockCommunity(scope);
        }
    }

    /** מי נספר, לאיזה צד ודרך מי. הצעה סגורה נקראת מהצילום שנשמר בסיום ולא מחושבת מחדש. */
    public Map<Long, Resolution> resolve(Proposal proposal) {
        if (proposal.finalized()) {
            return dbUtils.findSnapshots(proposal.id());
        }
        return VoteCounter.resolve(
                dbUtils.findMemberIds(proposal.scope()),
                dbUtils.findVotes(proposal.id()),
                dbUtils.findGeneralDelegates(proposal.scope()),
                dbUtils.findTopicDelegates(proposal.scope(), proposal.topic()));
    }

    /** כמה חברים נספרים עכשיו אחרת: לצד אחר או דרך אדם אחר. */
    public static int countAffected(Map<Long, Resolution> before, Map<Long, Resolution> after) {
        return (int) after.entrySet().stream()
                .filter(entry -> {
                    Resolution old = before.get(entry.getKey());
                    Resolution now = entry.getValue();
                    boolean bothUncounted = old != null && old.choice() == null && now.choice() == null;
                    return !bothUncounted && !Objects.equals(old, now);
                }).count();
    }

    public void record(Proposal proposal, long actorId, EventType type, Choice choice, int affected,
                       String description, Map<Long, Resolution> before, Map<Long, Resolution> after) {
        Tally old = Tally.of(before.values());
        Tally now = Tally.of(after.values());
        dbUtils.insertEvent(proposal.id(), actorId, type, choice, affected, description, now,
                now.totalFor() - old.totalFor(), now.totalAgainst() - old.totalAgainst(), clock.instant());
        publisher.publishEvent(new BoardChanged(proposal.id()));
    }

    public void announce(long proposalId) {
        publisher.publishEvent(new BoardChanged(proposalId));
    }

    public List<Proposal> openProposals(String scope) {
        return dbUtils.findOpenProposals(scope, clock.instant());
    }

    public Instant now() {
        return clock.instant();
    }

    /**
     * בקהילה האמיתית שומרים על פרטיות ולא רושמים שמות. בקהילות המדומות השמות מוצגים כדי להסביר את התוצאה.
     */
    public static String nameFor(AppUser user) {
        return user.scope().equals(DbUtils.REAL) ? "חבר או חברת קהילה" : user.displayName();
    }

    static String describeInfluence(int affected, boolean actorIncluded) {
        if (affected == 0) {
            return "אף קול לא הושפע.";
        }
        if (!actorIncluded) {
            return "הושפעו " + affected + " קולות.";
        }
        return affected == 1 ? "הושפע רק הקול האישי."
                : "הושפעו " + affected + " קולות: הקול האישי ועוד "
                  + (affected == 2 ? "מיוצג אחד." : (affected - 1) + " מיוצגים.");
    }
}
