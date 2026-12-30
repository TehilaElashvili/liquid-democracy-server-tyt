package com.college.controllers;

import com.college.config.AuthInterceptor;
import com.college.models.AppUser;
import com.college.models.Proposal;
import com.college.responses.*;
import com.college.services.SimulationService;
import com.college.services.TallyService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class SimulationController {

    public record SimulationRequest(String title, String description, String topic, int minutes) {
    }

    private final SimulationService simulationService;
    private final TallyService tallyService;

    public SimulationController(SimulationService simulationService, TallyService tallyService) {
        this.simulationService = simulationService;
        this.tallyService = tallyService;
    }

    @PostMapping("/simulations")
    public ResponseEntity<BasicResponse> start(
            @RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user, @RequestBody SimulationRequest request) {
        try {
            return created(simulationService.startSimulation(
                    user, request.title(), request.description(), request.topic(), request.minutes()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(ErrorResponse.INVALID_INPUT, e.getMessage()));
        }
    }

    @PostMapping("/simulations/four-members")
    public ResponseEntity<BasicResponse> startFourMembers() {
        return created(simulationService.startFourMemberScenario());
    }

    private ResponseEntity<BasicResponse> created(Proposal proposal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ProposalResponse(ProposalView.of(proposal, tallyService.now())));
    }
}
