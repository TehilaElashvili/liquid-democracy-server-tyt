package com.college.controllers;

import com.college.config.AuthInterceptor;
import com.college.models.AppUser;
import com.college.models.Choice;
import com.college.models.Proposal;
import com.college.responses.*;
import com.college.services.*;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/proposals/{id}")
public class VotingController {

    private final ProposalService proposalService;
    private final VotingService votingService;
    private final TallyService tallyService;
    private final BoardBroadcaster broadcaster;

    public VotingController(ProposalService proposalService, VotingService votingService,
                            TallyService tallyService, BoardBroadcaster broadcaster) {
        this.proposalService = proposalService;
        this.votingService = votingService;
        this.tallyService = tallyService;
        this.broadcaster = broadcaster;
    }

    @GetMapping("/board")
    public BoardResponse board(@RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user, @PathVariable long id) {
        requireVisible(user, id);
        return votingService.board(id);
    }

    /** חיבור פתוח שדרכו השרת שולח את הלוח בכל פעם שהוא משתנה. */
    @GetMapping(path = "/live", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter live(@RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user, @PathVariable long id) {
        requireVisible(user, id);
        return broadcaster.subscribe(id);
    }

    @GetMapping("/my-vote")
    public MyVoteResponse myVote(@RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user, @PathVariable long id) {
        requireVisible(user, id);
        return votingService.myVote(user, id);
    }

    @PutMapping("/vote")
    public MyVoteResponse vote(@RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user,
                               @PathVariable long id, @RequestParam Choice choice) {
        requireParticipation(user, id);
        votingService.vote(user, id, choice);
        return votingService.myVote(user, id);
    }

    @DeleteMapping("/vote")
    public MyVoteResponse cancelVote(@RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user,
                                     @PathVariable long id) {
        requireParticipation(user, id);
        votingService.cancelVote(user, id);
        return votingService.myVote(user, id);
    }

    private Proposal requireVisible(AppUser user, long id) {
        Proposal proposal = proposalService.find(user, id).orElseThrow(() ->
                new ActionRejectedException(ErrorResponse.NOT_FOUND, "ההצעה לא נמצאה."));
        tallyService.finalizeDue(proposal.scope());
        return proposal;
    }

    private void requireParticipation(AppUser user, long id) {
        if (requireVisible(user, id).simulation()) {
            throw new ActionRejectedException(ErrorResponse.WATCH_ONLY, "בסימולציה אפשר לצפות בלבד.");
        }
    }
}
