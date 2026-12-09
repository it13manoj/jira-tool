package com.prakalpa.api.controllers;


import com.prakalpa.api.config.RoleConstants;
import com.prakalpa.api.models.Stages;
import com.prakalpa.api.models.Tasks;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.services.AuthUserService;
import com.prakalpa.api.services.TaskServices;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/users/tasks")
public class TaskController {

    @Autowired
    private TaskServices taskServices;

    @Autowired
    private AuthUserService authUserService;

    @PreAuthorize(RoleConstants.HAS_MANAGEMENT_ACCESS)
    @PostMapping(path = "/create")
    public ResponseEntity<?> create(@RequestBody Tasks tasks) {
        taskServices.create(tasks);
        return ResponseEntity.ok("Tasks successfully!");
    }

    @GetMapping(path = "/find")
    public ResponseEntity<?> find() {
        List<Tasks> tasks = taskServices.findAll();
        return ResponseEntity.ok(tasks);
    }

    @GetMapping(path = "/assign-to")
    public ResponseEntity<?> assignTo() {
        List<Tasks> tasks = taskServices.AssignTask();
        return ResponseEntity.ok(tasks);
    }

    @PatchMapping(path = "/change-stage/{id}")
    public ResponseEntity<?> changeStage(
            @RequestBody Stages stage,
            @PathVariable("id") Long id,
            Authentication authentication) {
        Tasks task = taskServices.findById(id);
        if (task == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Task not found");
        }
        if (!RoleConstants.hasAnyRole(authentication, RoleConstants.MANAGEMENT_ROLES)) {
            Users loggedInUser = authUserService.getLoggedInUser();
            if (loggedInUser == null
                    || task.getAssignTo() == null
                    || !task.getAssignTo().getId().equals(loggedInUser.getId())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body("You can only move tickets assigned to you");
            }
        }
        taskServices.changeState(stage, id);
        return ResponseEntity.ok("Successfully Updated Stage!");
    }
}
