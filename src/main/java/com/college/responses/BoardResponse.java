package com.college.responses;

import com.college.models.Tally;
import com.college.models.VoteEvent;

import java.time.Instant;
import java.util.List;

/** לוח התוצאות המלא. צופה שמצטרף באמצע מקבל אותו מיד, בלי תלות בעדכונים קודמים. */
public class BoardResponse extends BasicResponse {
    private final Instant serverTime;
    private final ProposalView proposal;
    private final Tally tally;
    private final List<VoteEvent> events;

    public BoardResponse(Instant serverTime, ProposalView proposal, Tally tally, List<VoteEvent> events) {
        super(true, null);
        this.serverTime = serverTime;
        this.proposal = proposal;
        this.tally = tally;
        this.events = events;
    }

    public Instant getServerTime() {
        return serverTime;
    }

    public ProposalView getProposal() {
        return proposal;
    }

    public Tally getTally() {
        return tally;
    }

    public List<VoteEvent> getEvents() {
        return events;
    }
}
