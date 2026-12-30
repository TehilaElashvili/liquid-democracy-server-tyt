package com.college.services;

import com.college.responses.BoardResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * שולח את הלוח לכל הצופים ב-Server-Sent Events.
 * בכל עדכון נשלח הלוח המלא, ולכן עדכון שאבד או איחוד של כמה עדכונים לא יוצרים טעות אצל הצופה.
 */
@Component
public class BoardBroadcaster {

    private static final Logger LOGGER = LoggerFactory.getLogger(BoardBroadcaster.class);

    private final VotingService votingService;
    private final Map<Long, Set<SseEmitter>> viewers = new ConcurrentHashMap<>();
    private final Set<Long> changed = ConcurrentHashMap.newKeySet();

    public BoardBroadcaster(VotingService votingService) {
        this.votingService = votingService;
    }

    public SseEmitter subscribe(long proposalId) {
        SseEmitter emitter = new SseEmitter(0L); // בלי הגבלת זמן. צופה שהתנתק מתגלה בשליחה הבאה
        Set<SseEmitter> group = viewers.computeIfAbsent(proposalId, id -> ConcurrentHashMap.newKeySet());
        Runnable leave = () -> group.remove(emitter);
        emitter.onCompletion(leave);
        emitter.onTimeout(leave);
        emitter.onError(error -> leave.run());
        // נרשמים לפני שקוראים את הלוח, כדי ששינוי שקורה בין לבין לא יתפספס.
        group.add(emitter);
        send(emitter, group, SseEmitter.event().name("board").data(votingService.board(proposalId)));
        return emitter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onBoardChanged(BoardChanged event) {
        changed.add(event.proposalId());
    }

    /** נקרא כמה פעמים בשנייה. כמה שינויים שקרו יחד נשלחים כלוח אחד. */
    public void sendChanges() {
        for (Long proposalId : Set.copyOf(changed)) {
            changed.remove(proposalId); // מסירים לפני הקריאה, כדי ששינוי חדש יסומן שוב
            Set<SseEmitter> group = viewers.get(proposalId);
            if (group == null || group.isEmpty()) {
                continue;
            }
            try {
                BoardResponse board = votingService.board(proposalId);
                group.forEach(emitter -> send(emitter, group, SseEmitter.event().name("board").data(board)));
            } catch (RuntimeException e) {
                changed.add(proposalId);
                LOGGER.warn("Could not send board {}", proposalId, e);
            }
        }
    }

    /** הודעה ריקה ששומרת על החיבור ומגלה צופים שהתנתקו. */
    public void sendHeartbeat() {
        viewers.values().forEach(group ->
                group.forEach(emitter -> send(emitter, group, SseEmitter.event().comment("ping"))));
    }

    /** סוגרים את החיבורים בכיבוי השרת, כדי שהוא לא יחכה להם. הדפדפן יתחבר שוב לבד. */
    @EventListener(ContextClosedEvent.class)
    public void disconnectAll() {
        viewers.values().forEach(group -> group.forEach(SseEmitter::complete));
    }

    private static void send(SseEmitter emitter, Set<SseEmitter> group, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            group.remove(emitter);
        }
    }
}
