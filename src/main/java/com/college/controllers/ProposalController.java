package com.college.controllers;

import com.college.config.AuthInterceptor;
import com.college.models.AppUser;
import com.college.responses.*;
import com.college.services.ProposalService;
import com.college.utils.Definitions;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.time.Instant;

@RestController
@RequestMapping("/proposals")
public class ProposalController {

    public record PublishRequest(String title, String description, String topic, Instant opensAt, Instant closesAt) {
    }

    private final ProposalService proposalService;
    private final Clock clock;

    public ProposalController(ProposalService proposalService, Clock clock) {
        this.proposalService = proposalService;
        this.clock = clock;
    }

    @GetMapping
    public ProposalsResponse list(@RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user) {
        Instant now = clock.instant();
        return new ProposalsResponse(now, Definitions.TOPICS, proposalService.findAll(user).stream()
                .map(proposal -> ProposalView.of(proposal, now)).toList());
    }

    @GetMapping("/{id}")
    public ResponseEntity<BasicResponse> one(
            @RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user, @PathVariable long id) {
        return proposalService.find(user, id)
                .<ResponseEntity<BasicResponse>>map(proposal -> ResponseEntity.ok(
                        new ProposalResponse(ProposalView.of(proposal, clock.instant()))))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(new ErrorResponse(ErrorResponse.NOT_FOUND, "ההצעה לא נמצאה.")));
    }

    @PostMapping
    public ResponseEntity<BasicResponse> publish(
            @RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user, @RequestBody PublishRequest request) {
        try {
            var proposal = proposalService.publish(user, request.title(), request.description(), request.topic(),
                    request.opensAt(), request.closesAt());
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(new ProposalResponse(ProposalView.of(proposal, clock.instant())));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(ErrorResponse.INVALID_INPUT, e.getMessage()));
        }
    }
}
