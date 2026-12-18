package com.prakalpa.api.controllers;

import com.prakalpa.api.config.RoleConstants;
import com.prakalpa.api.models.Stages;
import com.prakalpa.api.services.StageServices;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/users/stage")
public class StageController {

    @Autowired
    private StageServices services;

    @PreAuthorize(RoleConstants.HAS_LEAD_ACCESS)
    @PostMapping(path = "/create")
    public ResponseEntity<?> create(@RequestBody Stages stages) {
        if (stages == null || stages.getStagesName() == null || stages.getStagesName().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Status name is required"));
        }
        Stages saved = services.saveStage(stages);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @GetMapping(path = "/find")
    public ResponseEntity<?> find() {
        List<Stages> stages = services.findAll();
        return ResponseEntity.ok(stages);
    }

    @GetMapping(path = "/get-stages")
    public ResponseEntity<?> getStages() {
        List<Stages> stages = services.getStages();
        return ResponseEntity.ok(stages);
    }

    @GetMapping(path = "/issue-types")
    public ResponseEntity<?> issueType() {
        List<Stages> stages = services.findIssueType();
        return ResponseEntity.ok(stages);
    }
}
