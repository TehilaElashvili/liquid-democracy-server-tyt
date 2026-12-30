package com.college.services;

import com.college.models.*;
import com.college.models.SimulationAction.Type;
import com.college.responses.ErrorResponse;
import com.college.utils.DbUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * מתכנן סימולציות ומריץ אותן.
 * כל פעולה מדומה עוברת דרך VotingService ו-DelegationService, כמו פעולה של משתמש אמיתי.
 */
@Service
public class SimulationService {

    public static final List<Integer> ALLOWED_MINUTES = List.of(2, 5, 10);
    private static final Logger LOGGER = LoggerFactory.getLogger(SimulationService.class);

    private final DbUtils dbUtils;
    private final TallyService tallyService;
    private final ProposalService proposalService;
    private final VotingService votingService;
    private final DelegationService delegationService;
    private final TransactionTemplate transaction;

    public SimulationService(DbUtils dbUtils, TallyService tallyService, ProposalService proposalService,
                             VotingService votingService, DelegationService delegationService,
                             TransactionTemplate transaction) {
        this.dbUtils = dbUtils;
        this.tallyService = tallyService;
        this.proposalService = proposalService;
        this.votingService = votingService;
        this.delegationService = delegationService;
        this.transaction = transaction;
    }

    /** פותח הצבעה בקהילת 1,000 החברים המדומים. */
    @Transactional
    public Proposal startSimulation(AppUser author, String title, String description, String topic, int minutes) {
        if (!ALLOWED_MINUTES.contains(minutes)) {
            throw new IllegalArgumentException("אפשר לבחור סימולציה של 2, 5 או 10 דקות.");
        }
        prepare(DbUtils.SIM_1000, "כבר רצה סימולציה. אפשר לצפות בה ולהתחיל חדשה כשהיא תסתיים.");
        List<Long> members = dbUtils.findMemberIds(DbUtils.SIM_1000);
        Map<Long, Long> delegates = DemoCommunity.startingDelegations(members);
        dbUtils.replaceDelegations(DbUtils.SIM_1000, delegates);

        Instant start = tallyService.now();
        Duration length = Duration.ofMinutes(minutes);
        Proposal proposal = proposalService.publish(author, title, description, topic,
                null, start.plus(length), DbUtils.SIM_1000, true);
        dbUtils.insertSimulationActions(plan(proposal.id(), start, length, members, delegates));
        return proposal;
    }

    /** תרחיש ארבעת החברים מהמטלה, כולל הפעולות שאחרי הסגירה. */
    @Transactional
    public Proposal startFourMemberScenario() {
        prepare(DbUtils.TEST_4, "יש כבר הצבעה פתוחה בקהילת ארבעת החברים. אפשר להתחיל שוב כשהיא תיסגר.");
        dbUtils.replaceDelegations(DbUtils.TEST_4, Map.of());
        long noa = demoUser("demo_noa").id();
        long omer = demoUser("demo_omer").id();
        long yael = demoUser("demo_yael").id();
        AppUser dani = demoUser("demo_dani");

        Instant start = tallyService.now();
        Proposal proposal = proposalService.publish(dani, "האם להוסיף הסעה לקמפוס?",
                "תרחיש הבדיקה עם ארבעה חברים. אחרי כל פעולה משווים את הספירה לתוצאה הצפויה.", "תחבורה",
                null, start.plusSeconds(45), DbUtils.TEST_4, true);
        long id = proposal.id();
        dbUtils.insertSimulationActions(List.of(
                action(id, start, 4, noa, Type.DELEGATE, null, omer, "0,0,4"),
                action(id, start, 8, omer, Type.DELEGATE, null, yael, "0,0,4"),
                action(id, start, 12, yael, Type.DELEGATE, null, noa, "0,0,4"), // נדחית: מעגל
                action(id, start, 17, dani.id(), Type.VOTE, Choice.AGAINST, null, "0,1,3"),
                action(id, start, 22, yael, Type.VOTE, Choice.FOR, null, "3,1,0"),
                action(id, start, 27, omer, Type.VOTE, Choice.AGAINST, null, "1,3,0"),
                action(id, start, 32, noa, Type.VOTE, Choice.FOR, null, "2,2,0"),
                action(id, start, 37, noa, Type.CANCEL_VOTE, null, null, "1,3,0"),
                action(id, start, 49, noa, Type.REMOVE_DELEGATE, null, null, "1,3,0"),
                action(id, start, 53, yael, Type.VOTE, Choice.AGAINST, null, "1,3,0"))); // נדחית: ההצבעה נסגרה
        return proposal;
    }

    private void prepare(String scope, String busyMessage) {
        tallyService.lockCommunity(scope);
        if (dbUtils.hasUnclosedProposal(scope, tallyService.now())) {
            throw new ActionRejectedException(ErrorResponse.SIMULATION_RUNNING, busyMessage);
        }
    }

    private AppUser demoUser(String username) {
        return dbUtils.findUserByUsername(username).orElseThrow();
    }

    private static SimulationAction action(long proposalId, Instant start, int second, long actor, Type type,
                                           Choice choice, Long delegate, String expected) {
        return new SimulationAction(0, proposalId, start.plusSeconds(second), actor, type, choice, delegate, expected);
    }

    /** כ-190 פעולות: מובילים מצביעים מוקדם, מיוצגים מצביעים אחריהם בעצמם, ואחרים מתחרטים או מחליפים נציג. */
    static List<SimulationAction> plan(long proposalId, Instant start, Duration length,
                                       List<Long> members, Map<Long, Long> delegates) {
        Random random = new Random(proposalId);
        List<SimulationAction> actions = new ArrayList<>();
        int leaders = DemoCommunity.LEADERS;
        int connectorsEnd = leaders + DemoCommunity.CONNECTORS;
        class Planner {
            void add(double from, double to, long actor, Type type, Choice choice, Long delegate) {
                double moment = from + (to - from) * random.nextDouble();
                actions.add(new SimulationAction(0, proposalId,
                        start.plusMillis((long) (length.toMillis() * moment)), actor, type, choice, delegate, null));
            }
        }
        Planner planner = new Planner();

        for (int i = 0; i < leaders - 3; i++) { // שלושה מובילים לא מצביעים, והקולות שלהם נשארים בלי הכרעה
            Choice first = random.nextDouble() < 0.55 ? Choice.FOR : Choice.AGAINST;
            planner.add(0.02, 0.55, members.get(i), Type.VOTE, first, null);
            if (i % 3 == 0) {
                planner.add(0.65, 0.92, members.get(i), Type.VOTE,
                        first == Choice.FOR ? Choice.AGAINST : Choice.FOR, null);
            }
        }
        for (int i = leaders; i < connectorsEnd; i++) {
            long actor = members.get(i);
            if (i % 2 == 0) {
                planner.add(0.10, 0.70, actor, Type.VOTE, randomChoice(random), null);
                if (i % 12 == 0) {
                    planner.add(0.72, 0.95, actor, Type.CANCEL_VOTE, null, null);
                }
            } else if (i % 7 == 0) {
                planner.add(0.20, 0.90, actor, Type.DELEGATE, null, members.get(random.nextInt(leaders)));
            } else if (i % 25 == 0) {
                planner.add(0.30, 0.90, actor, Type.REMOVE_DELEGATE, null, null);
            }
        }
        List<Long> others = new ArrayList<>(members.subList(connectorsEnd, members.size()));
        Collections.shuffle(others, random);
        others.subList(0, 100).forEach(actor ->
                planner.add(0.03, 0.96, actor, Type.VOTE, randomChoice(random), null));

        // מוביל שמנסה לבחור במי שכבר מיוצג על ידו. השרת אמור לדחות את המעגל.
        members.subList(connectorsEnd, members.size()).stream()
                .filter(member -> members.get(0).equals(delegates.get(member))).findFirst()
                .ifPresent(follower -> planner.add(0.45, 0.50, members.get(0), Type.DELEGATE, null, follower));

        actions.sort(Comparator.comparing(SimulationAction::runAt));
        return actions;
    }

    private static Choice randomChoice(Random random) {
        return random.nextBoolean() ? Choice.FOR : Choice.AGAINST;
    }

    /** הפעולות שמורות במסד, ולכן הסימולציה ממשיכה גם אחרי הפעלה מחדש של השרת. */
    public void runDueActions() {
        for (SimulationAction action : dbUtils.findDueActions(tallyService.now(), 50)) {
            AppUser actor = dbUtils.findUser(action.actorId()).orElseThrow();
            try {
                // הפעולה והסימון שבוצעה נשמרים יחד, ולכן היא לא תרוץ פעמיים.
                transaction.executeWithoutResult(status -> finish(action, actor, () -> perform(action, actor)));
            } catch (IllegalArgumentException | IllegalStateException rejected) {
                transaction.executeWithoutResult(status -> finish(action, actor, () ->
                        note(action, actor, EventType.REJECTED,
                                "הפעולה של " + actor.displayName() + " נדחתה. " + rejected.getMessage())));
            } catch (RuntimeException e) {
                LOGGER.error("Simulation action {} failed", action.id(), e);
                dbUtils.markActionDone(action.id());
            }
        }
    }

    private void finish(SimulationAction action, AppUser actor, Runnable work) {
        tallyService.lockCommunity(actor.scope());
        long lastEvent = dbUtils.findLastEventId(action.proposalId());
        work.run();
        if (dbUtils.findLastEventId(action.proposalId()) == lastEvent) {
            noteWithoutEffect(action, actor);
        }
        if (action.expected() != null) {
            dbUtils.setExpectedResult(dbUtils.findLastEventId(action.proposalId()), action.expected());
        }
        dbUtils.markActionDone(action.id());
    }

    private void perform(SimulationAction action, AppUser actor) {
        switch (action.type()) {
            case VOTE -> votingService.vote(actor, action.proposalId(), action.choice());
            case CANCEL_VOTE -> votingService.cancelVote(actor, action.proposalId());
            case DELEGATE -> delegationService.setGeneralDelegation(actor.id(), action.delegateId());
            case REMOVE_DELEGATE -> delegationService.removeGeneralDelegation(actor.id());
        }
    }

    private void noteWithoutEffect(SimulationAction action, AppUser actor) {
        String name = actor.displayName();
        switch (action.type()) {
            case VOTE -> note(action, actor, EventType.VOTE, name + ": אותה בחירה שוב. הספירה לא השתנתה.");
            case CANCEL_VOTE -> note(action, actor, EventType.VOTE_CANCELLED,
                    name + ": לא הייתה הצבעה אישית לבטל. הספירה לא השתנתה.");
            case DELEGATE -> note(action, actor, EventType.DELEGATED, "בחירת נציג על ידי " + name + ": "
                    + dbUtils.findDisplayName(action.delegateId()) + ". הספירה לא השתנתה.");
            case REMOVE_DELEGATE -> note(action, actor, EventType.DELEGATION_REMOVED,
                    "ביטול הנציג של " + name + ". הספירה לא השתנתה.");
        }
    }

    private void note(SimulationAction action, AppUser actor, EventType type, String description) {
        Proposal proposal = dbUtils.findProposal(action.proposalId()).orElseThrow();
        Map<Long, Resolution> current = tallyService.resolve(proposal);
        tallyService.record(proposal, actor.id(), type, action.choice(), 0, description, current, current);
    }
}
