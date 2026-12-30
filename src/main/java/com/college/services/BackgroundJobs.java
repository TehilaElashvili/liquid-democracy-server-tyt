package com.college.services;

import com.college.utils.DbUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/** העבודה שהשרת עושה בלי שמישהו ביקש: סגירת הצעות, הרצת סימולציה ועדכון הצופים. */
@Component
@ConditionalOnProperty(name = "app.jobs-enabled", matchIfMissing = true)
public class BackgroundJobs {

    private final TallyService tallyService;
    private final SimulationService simulationService;
    private final BoardBroadcaster broadcaster;
    private volatile boolean ready; // הטבלאות נוצרות רק בסוף עליית השרת

    public BackgroundJobs(TallyService tallyService, SimulationService simulationService,
                          BoardBroadcaster broadcaster) {
        this.tallyService = tallyService;
        this.simulationService = simulationService;
        this.broadcaster = broadcaster;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        ready = true;
    }

    @Scheduled(fixedDelay = 500)
    public void finalizeResults() {
        if (ready) {
            List.of(DbUtils.REAL, DbUtils.SIM_1000, DbUtils.TEST_4).forEach(tallyService::finalizeDue);
        }
    }

    @Scheduled(fixedDelay = 200)
    public void runSimulation() {
        if (ready) {
            simulationService.runDueActions();
        }
    }

    @Scheduled(fixedDelay = 200)
    public void updateViewers() {
        if (ready) {
            broadcaster.sendChanges();
        }
    }

    @Scheduled(fixedDelay = 15_000)
    public void keepViewersConnected() {
        broadcaster.sendHeartbeat();
    }
}
