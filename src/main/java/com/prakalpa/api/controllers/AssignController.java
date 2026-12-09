package com.prakalpa.api.controllers;

import com.prakalpa.api.config.RoleConstants;
import com.prakalpa.api.models.Assigns;
import com.prakalpa.api.models.Projects;
import com.prakalpa.api.models.Tasks;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.services.AssignServices;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/users/assign")
public class AssignController {
    @Autowired
    private AssignServices assignServices;

    @PreAuthorize(RoleConstants.HAS_MANAGEMENT_ACCESS)
    @PostMapping(path = "/create")
    public ResponseEntity<?> create(@RequestBody Map<String, Object> payload) {
        Assigns assigns = new Assigns();

        Long assignToId = extractId(payload.get("assignTo"));
        if (assignToId == null) {
            assignToId = extractId(payload.get("assignToId"));
        }
        if (assignToId == null) {
            assignToId = extractId(payload.get("userId"));
        }
        if (assignToId == null) {
            return ResponseEntity.badRequest().body("assignTo user ID is required");
        }
        Users assignTo = new Users();
        assignTo.setId(assignToId);
        assigns.setAssignTo(assignTo);

        Long projectId = extractId(payload.get("projects"));
        if (projectId == null) {
            projectId = extractId(payload.get("projectId"));
        }
        if (projectId != null) {
            Projects project = new Projects();
            project.setId(projectId);
            assigns.setProjects(project);
        }

        Long taskId = extractId(payload.get("tasks"));
        if (taskId == null) {
            taskId = extractId(payload.get("taskId"));
        }
        if (taskId != null) {
            Tasks task = new Tasks();
            task.setId(taskId);
            assigns.setTasks(task);
        }

        assignServices.create(assigns);
        return ResponseEntity.ok("Assigned successfully!");
    }

    @GetMapping(path = "/find")
    public ResponseEntity<?> find() {
        List<Assigns> assigns = assignServices.findAll();
        return ResponseEntity.ok(assigns);
    }

    private static Long extractId(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof Number n) {
            return n.longValue();
        }
        if (val instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        if (val instanceof Map<?, ?> m) {
            Object id = m.containsKey("id") ? m.get("id") : m.get("Id");
            return extractId(id);
        }
        return null;
    }
}
