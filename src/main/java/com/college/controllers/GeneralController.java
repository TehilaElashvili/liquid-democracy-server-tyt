package com.college.controllers;

import com.college.responses.BasicResponse;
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
@CrossOrigin(origins = "http://localhost:5173")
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
    public ResponseEntity<?> setGeneralDelegation(@RequestParam long delegatorId, @RequestParam long delegateId) {
        try {
            delegationService.setGeneralDelegation(delegatorId, delegateId);
            return ResponseEntity.ok(Map.of("success", true, "message", "הנציג הכללי נשמר בהצלחה"));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @DeleteMapping("/delegate-general")
    public ResponseEntity<?> removeGeneralDelegation(@RequestParam long delegatorId) {
        delegationService.removeGeneralDelegation(delegatorId);
        return ResponseEntity.ok(Map.of("success", true, "message", "האצלה כללית הוסרה"));
    }

    // --- האצלה לפי נושא ---
    @PostMapping("/delegate-topic")
    public ResponseEntity<?> setTopicDelegation(
            @RequestParam long delegatorId,
            @RequestParam String topic,
            @RequestParam long delegateId
    ) {
        try {
            delegationService.setTopicDelegation(delegatorId, topic, delegateId);
            return ResponseEntity.ok(Map.of("success", true, "message", "הנציג לנושא '" + topic + "' נשמר בהצלחה"));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @DeleteMapping("/delegate-topic")
    public ResponseEntity<?> removeTopicDelegation(@RequestParam long delegatorId, @RequestParam String topic) {
        delegationService.removeTopicDelegation(delegatorId, topic);
        return ResponseEntity.ok(Map.of("success", true, "message", "האצלה לנושא הוסרה"));
    }

    // --- המסלול של הקול שלי ---
    @GetMapping("/trace-vote-path")
    public ResponseEntity<?> traceVotePath(@RequestParam long proposalId, @RequestParam long userId) {
        try {
            List<Map<String, Object>> path = delegationService.traceVotePath(proposalId, userId);
            return ResponseEntity.ok(Map.of("success", true, "path", path));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }
}