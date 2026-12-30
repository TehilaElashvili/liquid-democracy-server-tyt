package com.college.controllers;

import com.college.config.AuthInterceptor;
import com.college.models.AppUser;
import com.college.responses.BasicResponse;
import com.college.responses.MembersResponse;
import com.college.responses.SystemInfoResponse;
import com.college.responses.TeamMembersResponse;
import com.college.services.DelegationService;
import com.college.utils.DbUtils;
import com.college.utils.Definitions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
public class GeneralController {

    @Autowired
    private DbUtils dbUtils;

    @Autowired
    private DelegationService delegationService;

    @RequestMapping(value = "/get-system-info", method = RequestMethod.GET)
    public BasicResponse getSystemInfo() {
        try {
            if (dbUtils.isTeamSchemaActive()) {
                return new SystemInfoResponse(Definitions.TEAM_NAME);
            }
        } catch (DataAccessException e) {
            return new BasicResponse(false, 1);
        }
        return new BasicResponse(false, 2);
    }

    @RequestMapping(value = "/get-team-members", method = RequestMethod.GET)
    public TeamMembersResponse getTeamMembers() {
        return new TeamMembersResponse(Definitions.TEAM_MEMBERS);
    }

    // --- האצלה כללית ---
    @PostMapping("/delegate-general")
    public ResponseEntity<?> setGeneralDelegation(
            @RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user,
            @RequestParam long delegateId
    ) {
        try {
            delegationService.setGeneralDelegation(user.id(), delegateId);
            return ResponseEntity.ok(Map.of("success", true, "message", "הנציג הכללי נשמר בהצלחה"));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @DeleteMapping("/delegate-general")
    public ResponseEntity<?> removeGeneralDelegation(@RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user) {
        delegationService.removeGeneralDelegation(user.id());
        return ResponseEntity.ok(Map.of("success", true, "message", "האצלה כללית הוסרה"));
    }

    /** חברי הקהילה שאפשר לבחור כנציגים, והנציג הכללי הנוכחי. */
    @GetMapping("/members")
    public MembersResponse getMembers(@RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user) {
        return new MembersResponse(
                dbUtils.findMembers(user.scope()).stream().filter(member -> member.id() != user.id()).toList(),
                delegationService.findGeneralDelegate(user.id()).orElse(null));
    }

    // --- האצלה לפי נושא ---
    @PostMapping("/delegate-topic")
    public ResponseEntity<?> setTopicDelegation(
            @RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user,
            @RequestParam String topic,
            @RequestParam long delegateId
    ) {
        try {
            delegationService.setTopicDelegation(user.id(), topic, delegateId);
            return ResponseEntity.ok(Map.of("success", true, "message", "הנציג לנושא '" + topic + "' נשמר בהצלחה"));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @DeleteMapping("/delegate-topic")
    public ResponseEntity<?> removeTopicDelegation(
            @RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user,
            @RequestParam String topic
    ) {
        try {
            delegationService.removeTopicDelegation(user.id(), topic);
            return ResponseEntity.ok(Map.of("success", true, "message", "האצלה לנושא הוסרה"));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // --- המסלול של הקול שלי ---
    @GetMapping("/trace-vote-path")
    public ResponseEntity<?> traceVotePath(
            @RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user,
            @RequestParam long proposalId
    ) {
        try {
            List<Map<String, Object>> path = delegationService.traceVotePath(proposalId, user.id());
            return ResponseEntity.ok(Map.of("success", true, "path", path));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }
}