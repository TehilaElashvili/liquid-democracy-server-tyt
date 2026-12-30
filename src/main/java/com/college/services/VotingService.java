package com.college.services;

import com.college.models.*;
import com.college.responses.BoardResponse;
import com.college.responses.ErrorResponse;
import com.college.responses.MyVoteResponse;
import com.college.responses.ProposalView;
import com.college.utils.DbUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;

/** הצבעה, ביטול הצבעה, לוח התוצאות ומצב הקול שלי. */
@Service
public class VotingService {

    private static final int EVENTS_ON_BOARD = 40;

    private final DbUtils dbUtils;
    private final TallyService tallyService;

    public VotingService(DbUtils dbUtils, TallyService tallyService) {
        this.dbUtils = dbUtils;
        this.tallyService = tallyService;
    }

    @Transactional
    public void vote(AppUser voter, long proposalId, Choice choice) {
        change(voter, proposalId, EventType.VOTE, choice);
    }

    /** אחרי הביטול הנציג חוזר לייצג את החבר, אם יש לו נציג. */
    @Transactional
    public void cancelVote(AppUser voter, long proposalId) {
        change(voter, proposalId, EventType.VOTE_CANCELLED, null);
    }

    private void change(AppUser voter, long proposalId, EventType type, Choice choice) {
        tallyService.lockCommunity(voter.scope());
        Proposal proposal = dbUtils.findProposal(proposalId, voter.scope()).orElseThrow(VotingService::notFound);
        requireOpen(proposal); // השעון נקרא אחרי הנעילה, כדי שהמתנה בתור לא תאפשר הצבעה מאוחרת

        Map<Long, Resolution> before = tallyService.resolve(proposal);
        if (choice == null) {
            dbUtils.deleteVote(proposalId, voter.id());
        } else {
            dbUtils.upsertVote(proposalId, voter.id(), choice);
        }
        Map<Long, Resolution> after = tallyService.resolve(proposal);
        if (after.equals(before)) {
            return; // למשל לחיצה כפולה על אותו כפתור
        }
        int affected = TallyService.countAffected(before, after);
        String action = choice != null
                ? "הצבעה" + (voter.scope().equals(DbUtils.REAL) ? "" : " " + choice.label())
                  + " של " + TallyService.nameFor(voter) + ". "
                : "ביטול ההצבעה של " + TallyService.nameFor(voter) + ". "
                  + (after.get(voter.id()).choice() == null ? "הקול לא נספר כרגע. " : "הקול חזר לנציג. ");
        tallyService.record(proposal, voter.id(), type, choice, affected,
                action + TallyService.describeInfluence(affected, true), before, after);
    }

    private void requireOpen(Proposal proposal) {
        ProposalStatus status = proposal.statusAt(tallyService.now());
        if (status == ProposalStatus.SCHEDULED) {
            throw new ActionRejectedException(ErrorResponse.VOTING_NOT_OPEN, "ההצבעה עוד לא נפתחה.");
        }
        if (status == ProposalStatus.CLOSED) {
            throw new ActionRejectedException(ErrorResponse.VOTING_NOT_OPEN,
                    "ההצבעה נסגרה ואי אפשר לשנות את הבחירה.");
        }
    }

    /** הלוח זהה לכל הצופים. כל הקריאות נעשות מאותו רגע במסד, כדי שהמספרים והאירועים יתאימו. */
    @Transactional(isolation = Isolation.REPEATABLE_READ, readOnly = true)
    public BoardResponse board(long proposalId) {
        Proposal proposal = dbUtils.findProposal(proposalId).orElseThrow(VotingService::notFound);
        Instant now = tallyService.now();
        return new BoardResponse(now, ProposalView.of(proposal, now),
                Tally.of(tallyService.resolve(proposal).values()),
                dbUtils.findEvents(proposalId, EVENTS_ON_BOARD, !proposal.scope().equals(DbUtils.REAL)));
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ, readOnly = true)
    public MyVoteResponse myVote(AppUser user, long proposalId) {
        Proposal proposal = dbUtils.findProposal(proposalId, user.scope()).orElseThrow(VotingService::notFound);
        ProposalStatus status = proposal.statusAt(tallyService.now());
        Resolution mine = tallyService.resolve(proposal).get(user.id());
        if (mine == null) {
            return new MyVoteResponse("NOT_ELIGIBLE", null, null,
                    "ההצבעה הסתיימה לפני שהצטרפת לקהילה.", null);
        }
        boolean self = mine.resolvedBy() != null && mine.resolvedBy() == user.id();
        String name = mine.resolvedBy() == null || self ? null : dbUtils.findDisplayName(mine.resolvedBy());
        String message;
        String hint = null;
        if (status == ProposalStatus.SCHEDULED) {
            message = "ההצבעה עוד לא נפתחה.";
            hint = self ? "אפשר לבחור נציג כבר עכשיו, או להצביע כשהיא תיפתח."
                    : "יש לך נציג. אפשר יהיה גם להצביע בעצמך כשהיא תיפתח.";
        } else if (mine.source() == Resolution.Source.DIRECT) {
            message = "הצבעת בעצמך " + mine.choice().label() + ".";
            hint = "ההצבעה האישית גוברת על הנציג בהצעה הזאת בלבד.";
        } else if (mine.source() == Resolution.Source.DELEGATED) {
            message = "הקול שלך נספר " + mine.choice().label() + " דרך " + name + ".";
            hint = "אפשר להצביע בעצמך, והבחירה שלך תגבר בהצעה הזאת בלבד.";
        } else if (self) {
            message = "הקול שלך לא נספר: לא הצבעת ואין לך נציג.";
            hint = "אפשר להצביע עכשיו או לבחור נציג.";
        } else {
            message = "הקול שלך לא נספר: אף אחד בשרשרת הנציגים שלך לא הצביע."
                    + (name == null ? "" : " השרשרת נעצרת אצל " + name + ".");
            hint = "אפשר להצביע עכשיו בעצמך, לחכות לנציג או להחליף אותו.";
        }
        return new MyVoteResponse(mine.source().name(), mine.choice(), name, message,
                status == ProposalStatus.CLOSED ? null : hint);
    }

    static ActionRejectedException notFound() {
        return new ActionRejectedException(ErrorResponse.NOT_FOUND, "ההצעה לא נמצאה.");
    }
}
