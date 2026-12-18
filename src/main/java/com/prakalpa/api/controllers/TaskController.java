package com.prakalpa.api.controllers;


import com.prakalpa.api.config.RoleConstants;
import com.prakalpa.api.models.Permissions;
import com.prakalpa.api.models.Priority;
import com.prakalpa.api.models.Projects;
import com.prakalpa.api.models.Stages;
import com.prakalpa.api.models.Tasks;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.services.AuthUserService;
import com.prakalpa.api.services.JiraSyncService;
import com.prakalpa.api.services.ProjectsServices;
import com.prakalpa.api.services.StageServices;
import com.prakalpa.api.services.TaskServices;
import com.prakalpa.api.utils.CustomException;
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

    @Autowired
    private ProjectsServices projectsServices;

    @Autowired
    private StageServices stageServices;

    @Autowired(required = false)
    private JiraSyncService jiraSyncService;

    @PreAuthorize(RoleConstants.HAS_MANAGEMENT_ACCESS)
    @PostMapping(path = "/create")
    public ResponseEntity<?> create(@RequestBody Map<String, Object> payload, Authentication authentication) {
        Tasks tasks = new Tasks();
        String summary = stringVal(payload, "summary", "Summary");
        if (summary == null || summary.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Task summary is required"));
        }
        tasks.setSummary(summary.trim());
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
            Projects targetProject = projectsServices.findOne(projectId).orElse(null);
            if (targetProject == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Project not found"));
            }
            if (!taskServices.canLeadManageProject(targetProject, authentication)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("message", "You can only create tasks for projects assigned to you as Team Lead"));
            }
            tasks.setProjects(targetProject);
        } else if (!RoleConstants.hasAnyRole(authentication, RoleConstants.MANAGER_ROLES)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Project selection is required"));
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

        Tasks saved = taskServices.create(tasks);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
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
    public ResponseEntity<?> find(
            @RequestParam(value = "projectId", required = false) Long projectId,
            Authentication authentication) {
        List<Tasks> tasks = filterByProjectId(taskServices.findVisibleTasks(authentication), projectId);
        return ResponseEntity.ok(tasks);
    }

    @GetMapping(path = "/{id}")
    public ResponseEntity<?> findById(@PathVariable("id") Long id, Authentication authentication) {
        Tasks task = taskServices.findById(id);
        if (task == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Task not found"));
        }
        if (!taskServices.canAccessTask(task, authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "You only have access to tasks assigned to you"));
        }
        return ResponseEntity.ok(task);
    }

    @GetMapping(path = "/assign-to")
    public ResponseEntity<?> assignTo(
            @RequestParam(value = "projectId", required = false) Long projectId,
            Authentication authentication) {
        List<Tasks> tasks = filterByProjectId(taskServices.findVisibleTasks(authentication), projectId);
        return ResponseEntity.ok(tasks);
    }

    private static List<Tasks> filterByProjectId(List<Tasks> tasks, Long projectId) {
        if (projectId == null) {
            return tasks;
        }
        return tasks.stream()
                .filter(t -> t.getProjects() != null && projectId.equals(t.getProjects().getId()))
                .toList();
    }

    @PreAuthorize(RoleConstants.HAS_MANAGEMENT_ACCESS)
    @PatchMapping(path = "/{id}/assign")
    public ResponseEntity<?> assignTaskToDeveloper(
            @PathVariable("id") Long id,
            @RequestBody Map<String, Object> body,
            Authentication authentication) {
        Tasks task = taskServices.findById(id);
        if (task == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Task not found"));
        }
        if (!taskServices.canLeadManageProject(task.getProjects(), authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "You can only assign tasks in your own projects"));
        }
        Long developerId = extractId(body.get("assignTo"));
        if (developerId == null) {
            developerId = extractId(body.get("assignToId"));
        }
        if (developerId == null) {
            developerId = extractId(body.get("userId"));
        }
        if (developerId == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Developer user ID is required"));
        }
        Tasks updated = taskServices.assignDeveloper(id, developerId);
        return ResponseEntity.ok(updated);
    }

    @PreAuthorize(RoleConstants.HAS_MANAGEMENT_ACCESS)
    @DeleteMapping(path = "/delete/{id}")
    public ResponseEntity<?> deleteTask(@PathVariable("id") Long id, Authentication authentication) {
        Tasks task = taskServices.findById(id);
        if (task == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Task not found"));
        }
        if (!taskServices.canLeadManageProject(task.getProjects(), authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "You can only delete tasks in your own projects"));
        }
        taskServices.deleteTask(id);
        return ResponseEntity.ok(Map.of("message", "Task deleted successfully"));
    }

    @PatchMapping(path = "/change-stage/{id}")
    public ResponseEntity<?> changeStage(
            @RequestBody Map<String, Object> body,
            @PathVariable("id") Long id,
            Authentication authentication) {
        Tasks task = taskServices.findById(id);
        if (task == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Task not found"));
        }
        if (!taskServices.canAccessTask(task, authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "You can only update status for tickets assigned to you"));
        }

        Long stageId = extractId(body.get("id"));
        if (stageId == null) {
            stageId = extractId(body.get("Id"));
        }
        if (stageId == null) {
            stageId = extractId(body.get("stageId"));
        }
        if (stageId == null) {
            stageId = extractId(body.get("stages"));
        }
        String stageName = stringVal(body, "stagesName", "stageName", "status");

        Stages stage = new Stages();
        if (stageId != null) {
            stage.setId(stageId);
        } else if (stageName != null && !stageName.isBlank()) {
            Stages matched = stageServices.findByName(stageName).orElse(null);
            if (matched == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Status not found: " + stageName));
            }
            stage.setId(matched.getId());
        } else {
            return ResponseEntity.badRequest().body(Map.of("message", "Target status ID or name is required"));
        }

        Tasks updated = taskServices.changeState(stage, id);
        return ResponseEntity.ok(updated);
    }

    @PostMapping(path = "/{id}/sync-jira")
    public ResponseEntity<?> syncTaskFromJira(@PathVariable("id") Long id, Authentication authentication) {
        Tasks task = taskServices.findById(id);
        if (task == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Task not found"));
        }
        if (!taskServices.canAccessTask(task, authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "You can only sync tasks assigned to you"));
        }
        if (jiraSyncService == null) {
            return ResponseEntity.ok(Map.of("syncedCommentsCount", 0));
        }
        try {
            return ResponseEntity.ok(jiraSyncService.syncTaskCommentsFromJira(id));
        } catch (CustomException ex) {
            return ResponseEntity.status(ex.getStatus()).body(Map.of("message", ex.getMessage()));
        }
    }
}
