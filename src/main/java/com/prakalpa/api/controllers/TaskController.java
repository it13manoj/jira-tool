package com.prakalpa.api.controllers;


import com.prakalpa.api.config.RoleConstants;
import com.prakalpa.api.models.Permissions;
import com.prakalpa.api.models.Priority;
import com.prakalpa.api.models.Projects;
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

import java.sql.Date;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/users/tasks")
public class TaskController {

    @Autowired
    private TaskServices taskServices;

    @Autowired
    private AuthUserService authUserService;

    @PreAuthorize(RoleConstants.HAS_MANAGEMENT_ACCESS)
    @PostMapping(path = "/create")
    public ResponseEntity<?> create(@RequestBody Map<String, Object> payload) {
        Tasks tasks = new Tasks();
        tasks.setSummary(stringVal(payload, "summary", "Summary"));
        tasks.setDescription(stringVal(payload, "description"));
        tasks.setEnvironment(stringVal(payload, "environment"));
        tasks.setComponents(stringVal(payload, "components"));
        tasks.setStoryPoint(longVal(payload.get("storyPoint"), 0L));
        tasks.setStatus(boolVal(payload.get("status"), true));

        String dueDateStr = stringVal(payload, "dueDate");
        if (dueDateStr != null && !dueDateStr.isBlank()) {
            try {
                tasks.setDueDate(Date.valueOf(dueDateStr.trim().substring(0, Math.min(10, dueDateStr.trim().length()))));
            } catch (IllegalArgumentException ignored) {
            }
        }

        Long projectId = extractId(payload.get("projects"));
        if (projectId == null) {
            projectId = extractId(payload.get("projectId"));
        }
        if (projectId != null) {
            Projects p = new Projects();
            p.setId(projectId);
            tasks.setProjects(p);
        }

        Long assignToId = extractId(payload.get("assignTo"));
        if (assignToId == null) {
            assignToId = extractId(payload.get("assignToId"));
        }
        if (assignToId == null) {
            assignToId = extractId(payload.get("assigneeId"));
        }
        if (assignToId == null) {
            assignToId = extractId(payload.get("assignee"));
        }
        if (assignToId == null) {
            assignToId = extractId(payload.get("userId"));
        }
        if (assignToId != null) {
            Users u = new Users();
            u.setId(assignToId);
            tasks.setAssignTo(u);
        }

        Long stageId = extractId(payload.get("stages"));
        if (stageId == null) {
            stageId = extractId(payload.get("stageId"));
        }
        if (stageId != null) {
            Stages s = new Stages();
            s.setId(stageId);
            tasks.setStages(s);
        }

        Long priorityId = extractId(payload.get("priority"));
        if (priorityId == null) {
            priorityId = extractId(payload.get("priorityId"));
        }
        if (priorityId != null) {
            Priority pr = new Priority();
            pr.setId(priorityId);
            tasks.setPriority(pr);
        }

        Long permissionId = extractId(payload.get("permissions"));
        if (permissionId == null) {
            permissionId = extractId(payload.get("permissionId"));
        }
        if (permissionId != null) {
            Permissions perm = new Permissions();
            perm.setId(permissionId);
            tasks.setPermissions(perm);
        }

        taskServices.create(tasks);
        return ResponseEntity.ok("Tasks successfully!");
    }

    private static String stringVal(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            Object val = map.get(key);
            if (val != null) {
                return String.valueOf(val);
            }
        }
        return null;
    }

    private static long longVal(Object val, long defaultVal) {
        Long parsed = extractId(val);
        return parsed != null ? parsed : defaultVal;
    }

    private static boolean boolVal(Object val, boolean defaultVal) {
        if (val instanceof Boolean b) {
            return b;
        }
        if (val != null) {
            return Boolean.parseBoolean(String.valueOf(val));
        }
        return defaultVal;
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

    @GetMapping(path = "/find")
    public ResponseEntity<?> find() {
        List<Tasks> tasks = taskServices.findAll();
        return ResponseEntity.ok(tasks);
    }

    @GetMapping(path = "/{id}")
    public ResponseEntity<?> findById(@PathVariable("id") Long id) {
        Tasks task = taskServices.findById(id);
        if (task == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Task not found");
        }
        return ResponseEntity.ok(task);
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
