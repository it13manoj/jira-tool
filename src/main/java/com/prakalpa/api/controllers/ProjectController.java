package com.prakalpa.api.controllers;

import com.prakalpa.api.config.RoleConstants;
import com.prakalpa.api.models.Projects;
import com.prakalpa.api.services.JiraSyncService;
import com.prakalpa.api.services.ProjectsServices;
import com.prakalpa.api.utils.CustomException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/users/projects")
public class ProjectController {
    @Autowired
    private ProjectsServices projectsServices;

    @Autowired
    private JiraSyncService jiraSyncService;

    @PreAuthorize(RoleConstants.HAS_MANAGER_ACCESS)
    @PostMapping(path = "/create")
    public ResponseEntity<?> create(@RequestBody Projects projects) {
        Projects saved = projectsServices.saveProject(projects);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PreAuthorize(RoleConstants.HAS_MANAGER_ACCESS)
    @PutMapping(path = "/update/{id}")
    public ResponseEntity<?> update(@PathVariable("id") Long id, @RequestBody Projects projects) {
        Projects updated = projectsServices.updateProject(id, projects);
        return ResponseEntity.ok(updated);
    }

    @PreAuthorize(RoleConstants.HAS_MANAGER_ACCESS)
    @PatchMapping(path = "/{id}/assign-lead")
    public ResponseEntity<?> assignLead(@PathVariable("id") Long id, @RequestBody Map<String, Object> body) {
        Object rawLeadId = body.get("leadId") != null ? body.get("leadId")
                : (body.get("userId") != null ? body.get("userId") : body.get("id"));
        if (rawLeadId == null && body.get("leads") instanceof Map<?, ?> leadsMap) {
            rawLeadId = leadsMap.get("id") != null ? leadsMap.get("id") : leadsMap.get("Id");
        }
        if (rawLeadId == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Team Lead ID is required"));
        }
        Long leadId = Long.parseLong(String.valueOf(rawLeadId).trim());
        Projects updated = projectsServices.assignLead(id, leadId);
        return ResponseEntity.ok(updated);
    }

    @PreAuthorize(RoleConstants.HAS_MANAGER_ACCESS)
    @DeleteMapping(path = "/delete/{id}")
    public ResponseEntity<?> delete(@PathVariable("id") Long id) {
        projectsServices.deleteProject(id);
        return ResponseEntity.ok(Map.of("message", "Project deleted successfully"));
    }

    @GetMapping(path = "/find")
    public ResponseEntity<?> find(Authentication authentication) {
        List<Projects> projects = projectsServices.findVisibleProjects(authentication);
        return ResponseEntity.ok(projects);
    }

    @PreAuthorize(RoleConstants.HAS_MANAGER_ACCESS)
    @GetMapping(path = "/jira-config")
    public ResponseEntity<?> getJiraConfig() {
        return ResponseEntity.ok(jiraSyncService.getSavedJiraConfigForCurrentUser());
    }

    @PreAuthorize(RoleConstants.HAS_MANAGER_ACCESS)
    @RequestMapping(path = "/jira-config", method = {RequestMethod.POST, RequestMethod.PUT})
    public ResponseEntity<?> saveJiraConfig(@RequestBody Map<String, Object> body) {
        try {
            return ResponseEntity.ok(jiraSyncService.saveJiraConfigForCurrentUser(body));
        } catch (CustomException ex) {
            return ResponseEntity.status(ex.getStatus()).body(Map.of("message", ex.getMessage()));
        }
    }

    @PreAuthorize(RoleConstants.HAS_MANAGER_ACCESS)
    @PostMapping(path = "/sync-jira")
    public ResponseEntity<?> syncFromJira(@RequestBody Map<String, Object> body) {
        try {
            return ResponseEntity.ok(jiraSyncService.syncProject(body));
        } catch (CustomException ex) {
            return ResponseEntity.status(ex.getStatus()).body(Map.of("message", ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("message", "Failed to sync project from Jira: " + ex.getMessage()));
        }
    }

    @PreAuthorize(RoleConstants.HAS_MANAGER_ACCESS)
    @PostMapping(path = "/{id}/sync-jira")
    public ResponseEntity<?> resyncFromJira(
            @PathVariable("id") Long id,
            @RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.ok(jiraSyncService.syncExistingProject(id, body));
        } catch (CustomException ex) {
            return ResponseEntity.status(ex.getStatus()).body(Map.of("message", ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("message", "Failed to sync project from Jira: " + ex.getMessage()));
        }
    }
}
