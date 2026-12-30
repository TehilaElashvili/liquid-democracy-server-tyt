package com.college.responses;

import java.time.Instant;
import java.util.List;

/** שעון השרת נשלח יחד עם ההצעות, כי השעון במחשב של המשתמש עלול להיות שונה. */
public class ProposalsResponse extends BasicResponse {
    private final Instant serverTime;
    private final List<String> topics;
    private final List<ProposalView> proposals;

    public ProposalsResponse(Instant serverTime, List<String> topics, List<ProposalView> proposals) {
        super(true, null);
        this.serverTime = serverTime;
        this.topics = topics;
        this.proposals = proposals;
    }

    public Instant getServerTime() {
        return serverTime;
    }

    public List<String> getTopics() {
        return topics;
    }

    public List<ProposalView> getProposals() {
        return proposals;
    }
}
