package com.college.responses;

public class ProposalResponse extends BasicResponse {
    private final ProposalView proposal;

    public ProposalResponse(ProposalView proposal) {
        super(true, null);
        this.proposal = proposal;
    }

    public ProposalView getProposal() {
        return proposal;
    }
}
