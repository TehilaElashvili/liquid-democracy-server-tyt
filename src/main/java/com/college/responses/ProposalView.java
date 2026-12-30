package com.college.responses;

import com.college.models.Proposal;
import com.college.models.ProposalStatus;

import java.time.Instant;

/** הצעה כפי שהאתר מציג אותה, יחד עם המצב שלה לפי שעון השרת. */
public record ProposalView(long id, String title, String description, String topic, String authorName,
                           Instant opensAt, Instant closesAt, ProposalStatus status,
                           String scope, boolean simulation) {

    public static ProposalView of(Proposal proposal, Instant now) {
        return new ProposalView(proposal.id(), proposal.title(), proposal.description(), proposal.topic(),
                proposal.authorName(), proposal.opensAt(), proposal.closesAt(), proposal.statusAt(now),
                proposal.scope(), proposal.simulation());
    }
}
