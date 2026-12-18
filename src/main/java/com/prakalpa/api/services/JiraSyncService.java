package com.prakalpa.api.services;

import com.prakalpa.api.models.*;
import com.prakalpa.api.repository.*;
import com.prakalpa.api.utils.CustomException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class JiraSyncService {

    private static final Logger log = LoggerFactory.getLogger(JiraSyncService.class);

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private TaskReposigory taskReposigory;

    @Autowired
    private CommentsRepository commentsRepository;

    @Autowired
    private UserGitConfigRepository userGitConfigRepository;

    @Autowired
    private CategoriesRepository categoriesRepository;

    @Autowired
    private ProjectTypeRepository projectTypeRepository;

    @Autowired
    private TemplateRepository templateRepository;

    @Autowired
    private StagesRepository stagesRepository;

    @Autowired
    private PriorityRepository priorityRepository;

    @Autowired
    private PermissionRepository permissionRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuthUserService authUserService;

    @Autowired
    private GitTokenStorageService gitTokenStorageService;

    @Value("${JIRA_BASE_URL:}")
    private String defaultJiraBaseUrl;

    @Value("${JIRA_EMAIL:}")
    private String defaultJiraEmail;

    @Value("${JIRA_API_TOKEN:}")
    private String defaultJiraApiToken;

    private RestClient restClient = RestClient.create();

    void setRestClient(RestClient restClient) {
        this.restClient = restClient;
    }

    public Map<String, Object> getSavedJiraConfigForCurrentUser() {
        Long userId = authUserService.getLoggedInUserId();
        Map<String, Object> saved = gitTokenStorageService.getJiraConfig(userId);
        String siteUrl = firstNonBlank(asString(saved.get("jiraSiteUrl")), defaultJiraBaseUrl);
        String email = firstNonBlank(asString(saved.get("jiraEmail")), defaultJiraEmail);
        boolean hasToken = Boolean.TRUE.equals(saved.get("hasJiraApiToken")) || !isBlank(defaultJiraApiToken);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jiraSiteUrl", siteUrl != null ? siteUrl : "");
        result.put("jiraEmail", email != null ? email : "");
        result.put("hasApiToken", hasToken);
        return result;
    }

    public Map<String, Object> saveJiraConfigForCurrentUser(Map<String, Object> body) {
        Long userId = authUserService.getLoggedInUserId();
        if (userId == null) {
            throw new CustomException("Unauthorized", HttpStatus.UNAUTHORIZED);
        }
        if (body == null) {
            throw new CustomException("Jira connection details are required");
        }
        Map<String, Object> existing = gitTokenStorageService.getJiraConfig(userId);
        String siteUrl = normalizeSiteUrl(firstNonBlank(
                asString(body.get("jiraSiteUrl")),
                asString(body.get("siteUrl")),
                asString(existing.get("jiraSiteUrl"))
        ));
        if (isBlank(siteUrl)) {
            throw new CustomException("Jira Site URL is required");
        }
        String email = firstNonBlank(
                asString(body.get("jiraEmail")),
                asString(body.get("email")),
                asString(existing.get("jiraEmail"))
        );
        if (isBlank(email)) {
            throw new CustomException("Atlassian Email is required");
        }
        String rawToken = firstNonBlank(
                asString(body.get("jiraApiToken")),
                asString(body.get("apiToken"))
        );
        boolean alreadyHasToken = Boolean.TRUE.equals(existing.get("hasJiraApiToken"));
        if (isBlank(rawToken) && !alreadyHasToken) {
            throw new CustomException("Jira API Token is required");
        }

        gitTokenStorageService.saveJiraConfig(userId, siteUrl, email, rawToken);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("message", "Jira connection details updated successfully");
        result.put("jiraSiteUrl", siteUrl);
        result.put("jiraEmail", email);
        result.put("hasApiToken", true);
        return result;
    }

    @Transactional
    public Map<String, Object> syncExistingProject(Long localProjectId, Map<String, Object> overrides) {
        Projects existing = projectRepository.findById(localProjectId)
                .orElseThrow(() -> new CustomException("Project not found"));
        Map<String, Object> payload = new LinkedHashMap<>();
        if (overrides != null) {
            payload.putAll(overrides);
        }
        if (isBlank(asString(payload.get("jiraProjectId"))) && isBlank(asString(payload.get("projectId")))) {
            String linkedId = firstNonBlank(existing.getJiraProjectId(), existing.getProjectKey());
            if (isBlank(linkedId)) {
                throw new CustomException("This project is not linked to a Jira project ID yet.");
            }
            payload.put("jiraProjectId", linkedId);
        }
        if (isBlank(asString(payload.get("jiraSiteUrl"))) && !isBlank(existing.getJiraSiteUrl())) {
            payload.put("jiraSiteUrl", existing.getJiraSiteUrl());
        }
        if (payload.get("leadUserId") == null && payload.get("leadId") == null
                && existing.getLeads() != null && existing.getLeads().getId() != null) {
            payload.put("leadUserId", existing.getLeads().getId());
        }
        return syncProject(payload);
    }

    @Transactional
    public Map<String, Object> syncProject(Map<String, Object> request) {
        if (request == null) {
            throw new CustomException("Sync payload is required");
        }

        String rawProjectInput = firstNonBlank(
                asString(request.get("jiraProjectId")),
                asString(request.get("projectId")),
                asString(request.get("projectKey"))
        );
        if (isBlank(rawProjectInput)) {
            throw new CustomException("Jira Project ID or Key is required");
        }
        String jiraProjectIdInput = extractProjectKeyOrId(rawProjectInput);

        Users currentManager = authUserService.getLoggedInUser();
        Long currentUserId = currentManager != null ? currentManager.getId() : null;
        Map<String, Object> savedConfig = gitTokenStorageService.getJiraConfig(currentUserId);

        String siteUrl = normalizeSiteUrl(firstNonBlank(
                asString(request.get("jiraSiteUrl")),
                asString(request.get("siteUrl")),
                extractSiteOriginFromUrl(rawProjectInput),
                asString(savedConfig.get("jiraSiteUrl")),
                defaultJiraBaseUrl
        ));
        if (isBlank(siteUrl)) {
            throw new CustomException("Jira Site URL is required (e.g. https://your-team.atlassian.net)");
        }

        String jiraEmail = firstNonBlank(
                asString(request.get("jiraEmail")),
                asString(request.get("email")),
                asString(savedConfig.get("jiraEmail")),
                defaultJiraEmail
        );
        String jiraApiToken = firstNonBlank(
                asString(request.get("jiraApiToken")),
                asString(request.get("apiToken")),
                asString(savedConfig.get("jiraApiToken")),
                defaultJiraApiToken
        );
        if (isBlank(jiraApiToken)) {
            throw new CustomException("Jira API Token is required");
        }

        String authHeader = buildAuthorizationHeader(jiraEmail, jiraApiToken);
        String encodedProject = URLEncoder.encode(jiraProjectIdInput.trim(), StandardCharsets.UTF_8);

        ResolvedJiraProject resolvedJira = fetchJiraProjectWithFallback(siteUrl, jiraProjectIdInput, encodedProject, authHeader);
        String apiBaseUrl = resolvedJira.apiBaseUrl();
        Map<String, Object> jiraProject = resolvedJira.project();
        if (jiraProject == null || jiraProject.isEmpty()) {
            throw new CustomException("Jira project not found: " + jiraProjectIdInput);
        }

        // Persist valid Jira connection credentials for this manager so re-syncs work seamlessly
        if (currentUserId != null) {
            gitTokenStorageService.saveJiraConfig(currentUserId, siteUrl, jiraEmail, jiraApiToken);
        }

        String remoteProjectId = firstNonBlank(asString(jiraProject.get("id")), jiraProjectIdInput);
        String remoteProjectKey = normalizeProjectKey(firstNonBlank(asString(jiraProject.get("key")), remoteProjectId));
        String remoteProjectName = firstNonBlank(asString(jiraProject.get("name")), remoteProjectKey);
        String remoteDescription = extractPlainText(jiraProject.get("description"));

        Long requestedLeadId = parseLong(request.get("leadUserId") != null ? request.get("leadUserId") : request.get("leadId"));
        Users projectLead = resolveProjectLead(requestedLeadId, asMap(jiraProject.get("lead")), currentManager);

        Categories category = resolveOrCreateCategory(extractNestedName(asMap(jiraProject.get("projectCategory")), "name"), currentManager);
        ProjectTypes projectType = resolveOrCreateProjectType(asString(jiraProject.get("projectTypeKey")), currentManager);
        Template template = resolveOrCreateTemplate(asString(jiraProject.get("style")), currentManager);
        List<Stages> syncedStages = syncProjectStatuses(apiBaseUrl, encodedProject, authHeader, currentManager);
        Stages defaultStage = syncedStages.isEmpty()
                ? resolveOrCreateStage("To Do", true, currentManager)
                : syncedStages.get(0);

        Projects project = findExistingProject(remoteProjectId, remoteProjectKey).orElseGet(Projects::new);
        project.setJiraProjectId(remoteProjectId);
        project.setJiraSiteUrl(siteUrl);
        project.setProjectKey(remoteProjectKey);
        project.setProjectName(remoteProjectName);
        project.setDescription(remoteDescription);
        String projectAvatar = extractAvatarUrl(asMap(jiraProject.get("avatarUrls")));
        if (!isBlank(projectAvatar)) {
            project.setAvatarUrl(truncate(projectAvatar, 500));
        }
        project.setProjectTypes(projectType);
        project.setTemplate(template);
        project.setCategories(category);
        project.setStages(defaultStage);
        project.setLeads(projectLead);
        project.setAssignee(projectLead != null ? projectLead.getUsername() : "Unassigned");
        project.setSyncedFromJira(true);
        project.setLastSyncedAt(LocalDateTime.now());
        if (project.getCreatedBy() == null) {
            project.setCreatedBy(currentManager);
        }
        if (project.getStatus() == null) {
            project.setStatus(1L);
        }

        Projects savedProject = projectRepository.save(project);

        List<Map<String, Object>> remoteIssues = fetchProjectIssues(apiBaseUrl, remoteProjectKey, authHeader);
        Permissions defaultPermission = resolveOrCreateDefaultPermission(currentManager);

        int createdTasks = 0;
        int updatedTasks = 0;
        int commentsSynced = 0;
        for (Map<String, Object> issue : remoteIssues) {
            String remoteIssueId = asString(issue.get("id"));
            String remoteIssueKey = asString(issue.get("key"));
            Map<String, Object> fields = asMap(issue.get("fields"));
            if (fields.isEmpty()) {
                continue;
            }

            Optional<Tasks> existingTaskOpt = findExistingTask(remoteIssueId, remoteIssueKey);
            boolean isNew = existingTaskOpt.isEmpty();
            Tasks task = existingTaskOpt.orElseGet(Tasks::new);

            String summary = firstNonBlank(asString(fields.get("summary")), remoteIssueKey, "Jira Issue");
            String description = extractPlainText(fields.get("description"));
            String statusName = extractNestedName(asMap(fields.get("status")), "name");
            String priorityName = extractNestedName(asMap(fields.get("priority")), "name");
            Users assigneeUser = resolveMatchedUser(asMap(fields.get("assignee")), projectLead != null ? projectLead : currentManager);
            Date dueDate = parseSqlDate(asString(fields.get("duedate")));
            String components = extractComponentNames(fields.get("components"));
            long storyPoint = parseStoryPoints(fields.get("customfield_10016"));

            task.setProjects(savedProject);
            task.setJiraIssueId(remoteIssueId);
            task.setJiraIssueKey(remoteIssueKey);
            task.setSummary(summary);
            task.setDescription(description);
            task.setStages(resolveOrCreateStage(firstNonBlank(statusName, "To Do"), true, currentManager));
            task.setPriority(resolveOrCreatePriority(firstNonBlank(priorityName, "Medium"), currentManager));
            task.setAssignTo(assigneeUser);
            task.setPermissions(defaultPermission);
            task.setDueDate(dueDate);
            task.setComponents(components);
            task.setStoryPoint(storyPoint);
            task.setEnvironment("Jira Sync");
            task.setStatus(true);
            if (task.getCreatedBy() == null) {
                task.setCreatedBy(currentManager);
            }

            Tasks savedTask = taskReposigory.save(task);
            if (!isBlank(remoteIssueKey)) {
                commentsSynced += syncCommentsForIssue(apiBaseUrl, remoteIssueKey, savedTask, authHeader, currentManager);
            }
            if (isNew) {
                createdTasks++;
            } else {
                updatedTasks++;
            }
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("message", "Synced project \"" + savedProject.getProjectName() + "\" (" + savedProject.getProjectKey() + ") from Jira");
        response.put("project", savedProject);
        response.put("syncedTasksCount", createdTasks + updatedTasks);
        response.put("createdTasksCount", createdTasks);
        response.put("updatedTasksCount", updatedTasks);
        response.put("commentsSyncedCount", commentsSynced);
        response.put("stagesSynced", syncedStages.size());
        return response;
    }

    @Transactional
    public Map<String, Object> syncTaskCommentsFromJira(Long taskId) {
        Tasks task = taskReposigory.findById(taskId)
                .orElseThrow(() -> new CustomException("Task not found", HttpStatus.NOT_FOUND));
        if (isBlank(task.getJiraIssueKey())) {
            return Map.of("syncedCommentsCount", 0, "message", "Task is not linked to a Jira issue");
        }
        JiraCredentials creds = resolveCredentialsForProject(task.getProjects());
        if (creds == null) {
            return Map.of("syncedCommentsCount", 0, "message", "No saved Jira credentials available");
        }
        String apiBaseUrl = resolveWorkingApiBaseUrl(creds.siteUrl(), creds.authHeader());
        if (apiBaseUrl == null) {
            return Map.of("syncedCommentsCount", 0, "message", "Unable to reach Jira API");
        }
        Users actor = resolveActorUser(task.getProjects());
        int synced = syncCommentsForIssue(apiBaseUrl, task.getJiraIssueKey(), task, creds.authHeader(), actor);
        return Map.of(
                "syncedCommentsCount", synced,
                "jiraIssueKey", task.getJiraIssueKey(),
                "message", "Synced " + synced + " comment(s) from Jira"
        );
    }

    @Transactional
    public void pushNewTaskToJira(Tasks savedTask) {
        if (savedTask == null || savedTask.getProjects() == null
                || !savedTask.getProjects().isSyncedFromJira()
                || !isBlank(savedTask.getJiraIssueKey())) {
            return;
        }
        Projects project = savedTask.getProjects();
        JiraCredentials creds = resolveCredentialsForProject(project);
        if (creds == null || isBlank(project.getProjectKey())) {
            log.warn("Skipping Jira task push for project {}: missing Jira credentials or project key", project.getId());
            return;
        }

        try {
            String apiBaseUrl = resolveWorkingApiBaseUrl(creds.siteUrl(), creds.authHeader());
            if (apiBaseUrl == null) {
                log.warn("Skipping Jira task push for task {}: Jira API base URL unreachable", savedTask.getId());
                return;
            }

            Map<String, Object> fieldsV3 = new LinkedHashMap<>();
            fieldsV3.put("project", Map.of("key", project.getProjectKey()));
            fieldsV3.put("summary", firstNonBlank(savedTask.getSummary(), "New Task"));
            fieldsV3.put("issuetype", Map.of("name", "Task"));
            if (!isBlank(savedTask.getDescription())) {
                fieldsV3.put("description", buildAdfDocument(savedTask.getDescription()));
            }

            Map<String, Object> createdIssue;
            try {
                createdIssue = postForMap(apiBaseUrl + "/rest/api/3/issue", creds.authHeader(), Map.of("fields", fieldsV3));
            } catch (HttpStatusCodeException ex) {
                if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
                    Map<String, Object> fieldsV2 = new LinkedHashMap<>(fieldsV3);
                    if (!isBlank(savedTask.getDescription())) {
                        fieldsV2.put("description", savedTask.getDescription());
                    }
                    createdIssue = postForMap(apiBaseUrl + "/rest/api/2/issue", creds.authHeader(), Map.of("fields", fieldsV2));
                } else {
                    throw ex;
                }
            }

            String remoteId = createdIssue != null ? asString(createdIssue.get("id")) : null;
            String remoteKey = createdIssue != null ? asString(createdIssue.get("key")) : null;
            if (!isBlank(remoteKey)) {
                savedTask.setJiraIssueId(remoteId);
                savedTask.setJiraIssueKey(remoteKey);
                taskReposigory.save(savedTask);

                if (savedTask.getStages() != null && !isBlank(savedTask.getStages().getStagesName())) {
                    pushTaskTransitionToJiraInternal(apiBaseUrl, remoteKey, savedTask.getStages().getStagesName(), creds.authHeader());
                }
            }
        } catch (Exception ex) {
            log.warn("Failed to push new local task {} to Jira: {}", savedTask.getId(), ex.getMessage());
        }
    }

    @Transactional
    public void pushCommentToJira(Tasks task, Comments savedComment) {
        if (task == null || isBlank(task.getJiraIssueKey())
                || savedComment == null || !isBlank(savedComment.getJiraCommentId())
                || isBlank(savedComment.getStatements())) {
            return;
        }
        JiraCredentials creds = resolveCredentialsForProject(task.getProjects());
        if (creds == null) {
            log.warn("Skipping Jira comment push for task {}: missing Jira credentials", task.getJiraIssueKey());
            return;
        }
        try {
            String apiBaseUrl = resolveWorkingApiBaseUrl(creds.siteUrl(), creds.authHeader());
            if (apiBaseUrl == null) {
                return;
            }
            String jiraBodyText = !isBlank(savedComment.getReplyToAuthorName())
                    && !savedComment.getStatements().trim().toLowerCase().startsWith("replying to ")
                    ? "Replying to " + savedComment.getReplyToAuthorName() + ":\n" + savedComment.getStatements()
                    : savedComment.getStatements();

            Map<String, Object> createdComment;
            try {
                createdComment = postForMap(
                        apiBaseUrl + "/rest/api/3/issue/" + task.getJiraIssueKey() + "/comment",
                        creds.authHeader(),
                        Map.of("body", buildAdfDocument(jiraBodyText))
                );
            } catch (HttpStatusCodeException ex) {
                if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
                    createdComment = postForMap(
                            apiBaseUrl + "/rest/api/2/issue/" + task.getJiraIssueKey() + "/comment",
                            creds.authHeader(),
                            Map.of("body", jiraBodyText)
                    );
                } else {
                    throw ex;
                }
            }

            String remoteCommentId = createdComment != null ? asString(createdComment.get("id")) : null;
            if (!isBlank(remoteCommentId)) {
                savedComment.setJiraCommentId(remoteCommentId);
                commentsRepository.save(savedComment);
            }
        } catch (Exception ex) {
            log.warn("Failed to push comment {} to Jira issue {}: {}", savedComment.getId(), task.getJiraIssueKey(), ex.getMessage());
        }
    }

    public void pushTaskTransitionToJira(Tasks task, String targetStageName) {
        if (task == null || isBlank(task.getJiraIssueKey()) || isBlank(targetStageName)) {
            return;
        }
        JiraCredentials creds = resolveCredentialsForProject(task.getProjects());
        if (creds == null) {
            return;
        }
        try {
            String apiBaseUrl = resolveWorkingApiBaseUrl(creds.siteUrl(), creds.authHeader());
            if (apiBaseUrl != null) {
                pushTaskTransitionToJiraInternal(apiBaseUrl, task.getJiraIssueKey(), targetStageName, creds.authHeader());
            }
        } catch (Exception ex) {
            log.warn("Failed to push status transition '{}' for Jira issue {}: {}", targetStageName, task.getJiraIssueKey(), ex.getMessage());
        }
    }

    private void pushTaskTransitionToJiraInternal(String apiBaseUrl, String issueKey, String targetStageName, String authHeader) {
        try {
            Map<String, Object> body = getForMap(apiBaseUrl + "/rest/api/3/issue/" + issueKey + "/transitions", authHeader);
            Object rawTransitions = body != null ? body.get("transitions") : null;
            if (!(rawTransitions instanceof List<?> list)) {
                return;
            }
            for (Object item : list) {
                Map<String, Object> tr = asMap(item);
                String transitionId = asString(tr.get("id"));
                String transitionName = asString(tr.get("name"));
                String toName = extractNestedName(asMap(tr.get("to")), "name");
                if (!isBlank(transitionId) && (targetStageName.equalsIgnoreCase(toName) || targetStageName.equalsIgnoreCase(transitionName))) {
                    postForMap(
                            apiBaseUrl + "/rest/api/3/issue/" + issueKey + "/transitions",
                            authHeader,
                            Map.of("transition", Map.of("id", transitionId))
                    );
                    return;
                }
            }
        } catch (Exception ex) {
            log.warn("Could not transition Jira issue {} to {}: {}", issueKey, targetStageName, ex.getMessage());
        }
    }

    private int syncCommentsForIssue(String apiBaseUrl, String issueKey, Tasks savedTask, String authHeader, Users fallbackActor) {
        Map<String, Object> body;
        try {
            body = getForMap(apiBaseUrl + "/rest/api/3/issue/" + issueKey + "/comment", authHeader);
        } catch (HttpStatusCodeException ex) {
            if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
                try {
                    body = getForMap(apiBaseUrl + "/rest/api/2/issue/" + issueKey + "/comment", authHeader);
                } catch (Exception ignored) {
                    return 0;
                }
            } else {
                log.warn("Could not fetch comments for Jira issue {}: {}", issueKey, ex.getMessage());
                return 0;
            }
        } catch (Exception ex) {
            log.warn("Could not fetch comments for Jira issue {}: {}", issueKey, ex.getMessage());
            return 0;
        }

        Object rawComments = body != null ? body.get("comments") : null;
        if (!(rawComments instanceof List<?> list) || list.isEmpty()) {
            return 0;
        }

        int count = 0;
        for (Object item : list) {
            Map<String, Object> remoteComment = asMap(item);
            String remoteCommentId = asString(remoteComment.get("id"));
            String statement = extractPlainText(remoteComment.get("body"));
            if (isBlank(statement)) {
                continue;
            }

            Comments comment = !isBlank(remoteCommentId)
                    ? commentsRepository.findByJiraCommentId(remoteCommentId).orElseGet(Comments::new)
                    : new Comments();
            Map<String, Object> authorMap = asMap(remoteComment.get("author"));
            Users author = resolveMatchedUser(authorMap, fallbackActor);
            String remoteAuthorName = firstNonBlank(
                    asString(authorMap.get("displayName")),
                    asString(authorMap.get("emailAddress")),
                    author != null ? author.getUsername() : "Jira User"
            );
            String remoteAuthorAvatar = extractAvatarUrl(asMap(authorMap.get("avatarUrls")));

            comment.setJiraCommentId(remoteCommentId);
            comment.setStatements(statement);
            comment.setTasks(savedTask);
            comment.setProjects(savedTask.getProjects());
            comment.setStatus(true);
            comment.setAuthorName(truncate(remoteAuthorName, 150));
            if (!isBlank(remoteAuthorAvatar)) {
                comment.setAuthorAvatarUrl(truncate(remoteAuthorAvatar, 500));
            } else if (author != null && !isBlank(author.getAvatarUrl())) {
                comment.setAuthorAvatarUrl(truncate(author.getAvatarUrl(), 500));
            }

            String remoteParentId = asString(remoteComment.get("parentId"));
            if (!isBlank(remoteParentId)) {
                commentsRepository.findByJiraCommentId(remoteParentId).ifPresent(parent -> {
                    comment.setParentCommentId(parent.getId());
                    String parentAuthor = firstNonBlank(
                            parent.getAuthorName(),
                            parent.getCreatedBy() != null ? parent.getCreatedBy().getFirstName() : null,
                            parent.getCreatedBy() != null ? parent.getCreatedBy().getUsername() : null
                    );
                    if (!isBlank(parentAuthor)) {
                        comment.setReplyToAuthorName(truncate(parentAuthor, 150));
                    }
                });
            }
            if (isBlank(comment.getReplyToAuthorName())) {
                String parsedReplyTo = extractReplyTargetAuthor(statement);
                if (!isBlank(parsedReplyTo)) {
                    comment.setReplyToAuthorName(truncate(parsedReplyTo, 150));
                }
            }

            if (comment.getAssignTo() == null) {
                comment.setAssignTo(savedTask.getAssignTo() != null ? savedTask.getAssignTo() : author);
            }
            if (comment.getCreatedBy() == null) {
                comment.setCreatedBy(author);
            }
            commentsRepository.save(comment);
            count++;
        }
        return count;
    }

    private record JiraCredentials(String siteUrl, String authHeader) {}

    private JiraCredentials resolveCredentialsForProject(Projects project) {
        List<Long> candidateUserIds = new ArrayList<>();
        if (project != null && project.getCreatedBy() != null && project.getCreatedBy().getId() != null) {
            candidateUserIds.add(project.getCreatedBy().getId());
        }
        try {
            Long currentId = authUserService.getLoggedInUserId();
            if (currentId != null && !candidateUserIds.contains(currentId)) {
                candidateUserIds.add(currentId);
            }
        } catch (Exception ignored) {
            // May be called without security context
        }
        if (project != null && project.getLeads() != null && project.getLeads().getId() != null
                && !candidateUserIds.contains(project.getLeads().getId())) {
            candidateUserIds.add(project.getLeads().getId());
        }

        String projectSiteUrl = project != null ? normalizeSiteUrl(project.getJiraSiteUrl()) : null;
        for (Long uid : candidateUserIds) {
            Map<String, Object> cfg = gitTokenStorageService.getJiraConfig(uid);
            String cfgUrl = normalizeSiteUrl(asString(cfg.get("jiraSiteUrl")));
            String url = firstNonBlank(cfgUrl, projectSiteUrl);
            String email = asString(cfg.get("jiraEmail"));
            String token = asString(cfg.get("jiraApiToken"));
            if (!isBlank(url) && !isBlank(token) && (isBlank(projectSiteUrl) || isBlank(cfgUrl) || projectSiteUrl.equalsIgnoreCase(cfgUrl))) {
                return new JiraCredentials(url, buildAuthorizationHeader(email, token));
            }
        }

        for (UserGitConfig entity : userGitConfigRepository.findAll()) {
            if (entity.getUserId() == null) {
                continue;
            }
            Map<String, Object> cfg = gitTokenStorageService.getJiraConfig(entity.getUserId());
            String cfgUrl = normalizeSiteUrl(asString(cfg.get("jiraSiteUrl")));
            String url = firstNonBlank(cfgUrl, projectSiteUrl);
            String email = asString(cfg.get("jiraEmail"));
            String token = asString(cfg.get("jiraApiToken"));
            if (!isBlank(url) && !isBlank(token) && (isBlank(projectSiteUrl) || isBlank(cfgUrl) || projectSiteUrl.equalsIgnoreCase(cfgUrl))) {
                return new JiraCredentials(url, buildAuthorizationHeader(email, token));
            }
        }

        String envUrl = normalizeSiteUrl(firstNonBlank(defaultJiraBaseUrl, projectSiteUrl));
        if (!isBlank(envUrl) && !isBlank(defaultJiraApiToken)) {
            return new JiraCredentials(envUrl, buildAuthorizationHeader(defaultJiraEmail, defaultJiraApiToken));
        }
        return null;
    }

    private Users resolveActorUser(Projects project) {
        try {
            return authUserService.getLoggedInUser();
        } catch (Exception ignored) {
            if (project != null && project.getLeads() != null) {
                return project.getLeads();
            }
            return project != null ? project.getCreatedBy() : null;
        }
    }

    private String resolveWorkingApiBaseUrl(String siteUrl, String authHeader) {
        if (isDirectSiteAuthenticated(siteUrl, authHeader)) {
            return siteUrl;
        }
        String scopedBase = resolveAtlassianCloudGatewayUrl(siteUrl);
        if (scopedBase != null) {
            return scopedBase;
        }
        return siteUrl;
    }

    private static Map<String, Object> buildAdfDocument(String text) {
        String safeText = text != null ? text : "";
        List<Map<String, Object>> paragraphs = new ArrayList<>();
        for (String line : safeText.split("\\r?\\n")) {
            Map<String, Object> paragraph = new LinkedHashMap<>();
            paragraph.put("type", "paragraph");
            if (line.isEmpty()) {
                paragraph.put("content", List.of());
            } else {
                paragraph.put("content", List.of(Map.of("type", "text", "text", line)));
            }
            paragraphs.add(paragraph);
        }
        if (paragraphs.isEmpty()) {
            paragraphs.add(Map.of("type", "paragraph", "content", List.of()));
        }
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("type", "doc");
        doc.put("version", 1);
        doc.put("content", paragraphs);
        return doc;
    }

    private Optional<Projects> findExistingProject(String jiraProjectId, String projectKey) {
        if (!isBlank(jiraProjectId)) {
            Optional<Projects> byJiraId = projectRepository.findByJiraProjectId(jiraProjectId);
            if (byJiraId.isPresent()) {
                return byJiraId;
            }
        }
        if (!isBlank(projectKey)) {
            return projectRepository.findByProjectKey(projectKey);
        }
        return Optional.empty();
    }

    private Optional<Tasks> findExistingTask(String jiraIssueId, String jiraIssueKey) {
        if (!isBlank(jiraIssueId)) {
            Optional<Tasks> byId = taskReposigory.findByJiraIssueId(jiraIssueId);
            if (byId.isPresent()) {
                return byId;
            }
        }
        if (!isBlank(jiraIssueKey)) {
            return taskReposigory.findByJiraIssueKey(jiraIssueKey);
        }
        return Optional.empty();
    }

    private record ResolvedJiraProject(String apiBaseUrl, Map<String, Object> project) {}

    private ResolvedJiraProject fetchJiraProjectWithFallback(
            String siteUrl,
            String projectKeyOrId,
            String encodedProject,
            String authHeader) {
        try {
            Map<String, Object> direct = getForMap(siteUrl + "/rest/api/3/project/" + encodedProject, authHeader);
            return new ResolvedJiraProject(siteUrl, direct);
        } catch (HttpStatusCodeException ex) {
            if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
                // Check whether auth actually succeeded on siteUrl; Jira hides private projects as 404 when unauthenticated
                boolean directAuthValid = isDirectSiteAuthenticated(siteUrl, authHeader);
                if (directAuthValid) {
                    try {
                        Map<String, Object> v2 = getForMap(siteUrl + "/rest/api/2/project/" + encodedProject, authHeader);
                        return new ResolvedJiraProject(siteUrl, v2);
                    } catch (HttpStatusCodeException v2Ex) {
                        throw translateJiraHttpException(v2Ex, "Jira project '" + projectKeyOrId + "' was not found");
                    }
                }
            }

            if (ex.getStatusCode() == HttpStatus.UNAUTHORIZED
                    || ex.getStatusCode() == HttpStatus.FORBIDDEN
                    || ex.getStatusCode() == HttpStatus.NOT_FOUND) {
                String scopedBase = resolveAtlassianCloudGatewayUrl(siteUrl);
                if (scopedBase != null) {
                    try {
                        Map<String, Object> scopedProject = getForMap(scopedBase + "/rest/api/3/project/" + encodedProject, authHeader);
                        return new ResolvedJiraProject(scopedBase, scopedProject);
                    } catch (HttpStatusCodeException scopedEx) {
                        throw translateJiraHttpException(scopedEx, "Failed to fetch project from Jira");
                    }
                }
            }
            throw translateJiraHttpException(ex, "Failed to fetch project from Jira");
        }
    }

    private boolean isDirectSiteAuthenticated(String siteUrl, String authHeader) {
        try {
            Map<String, Object> me = getForMap(siteUrl + "/rest/api/3/myself", authHeader);
            return me != null && !me.isEmpty();
        } catch (HttpStatusCodeException ex) {
            return false;
        }
    }

    private String resolveAtlassianCloudGatewayUrl(String siteUrl) {
        try {
            Map<String, Object> tenant = restClient.get()
                    .uri(siteUrl + "/_edge/tenant_info")
                    .header(HttpHeaders.ACCEPT, "application/json")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            String cloudId = tenant != null ? asString(tenant.get("cloudId")) : null;
            return !isBlank(cloudId) ? "https://api.atlassian.com/ex/jira/" + cloudId : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private List<Stages> syncProjectStatuses(String siteUrl, String encodedProject, String authHeader, Users actor) {
        List<Stages> result = new ArrayList<>();
        List<Map<String, Object>> issueTypeStatuses;
        try {
            issueTypeStatuses = getForList(siteUrl + "/rest/api/3/project/" + encodedProject + "/statuses", authHeader);
        } catch (HttpStatusCodeException ex) {
            try {
                issueTypeStatuses = getForList(siteUrl + "/rest/api/2/project/" + encodedProject + "/statuses", authHeader);
            } catch (Exception ignored) {
                return result;
            }
        } catch (Exception ignored) {
            return result;
        }

        Set<String> seenNames = new LinkedHashSet<>();
        for (Map<String, Object> issueTypeEntry : issueTypeStatuses) {
            Object rawStatuses = issueTypeEntry.get("statuses");
            if (!(rawStatuses instanceof List<?> statusList)) {
                continue;
            }
            for (Object item : statusList) {
                Map<String, Object> statusMap = asMap(item);
                String name = asString(statusMap.get("name"));
                if (!isBlank(name) && seenNames.add(name.trim().toLowerCase())) {
                    result.add(resolveOrCreateStage(name.trim(), true, actor));
                }
            }
        }
        return result;
    }

    private List<Map<String, Object>> fetchProjectIssues(String siteUrl, String projectKey, String authHeader) {
        String jql = URLEncoder.encode("project = " + projectKey + " ORDER BY updated DESC", StandardCharsets.UTF_8)
                .replace("+", "%20");
        String fields = "summary,description,status,priority,assignee,reporter,duedate,components,customfield_10016";

        List<String> candidateBases = List.of(
                siteUrl + "/rest/api/3/search/jql",
                siteUrl + "/rest/api/3/search",
                siteUrl + "/rest/api/2/search"
        );

        for (String base : candidateBases) {
            try {
                List<Map<String, Object>> collected = new ArrayList<>();
                String nextPageToken = null;
                int startAt = 0;

                for (int page = 0; page < 4; page++) {
                    StringBuilder url = new StringBuilder(base)
                            .append("?jql=").append(jql)
                            .append("&maxResults=50&fields=").append(fields);
                    if (base.endsWith("/search/jql")) {
                        if (!isBlank(nextPageToken)) {
                            url.append("&nextPageToken=").append(URLEncoder.encode(nextPageToken, StandardCharsets.UTF_8));
                        }
                    } else if (startAt > 0) {
                        url.append("&startAt=").append(startAt);
                    }

                    Map<String, Object> body = getForMap(url.toString(), authHeader);
                    Object rawIssues = body != null ? body.get("issues") : null;
                    if (rawIssues instanceof List<?> list && !list.isEmpty()) {
                        for (Object item : list) {
                            Map<String, Object> mapped = asMap(item);
                            if (!mapped.isEmpty()) {
                                collected.add(mapped);
                            }
                        }
                    } else {
                        break;
                    }

                    if (base.endsWith("/search/jql")) {
                        nextPageToken = asString(body.get("nextPageToken"));
                        if (Boolean.TRUE.equals(body.get("isLast")) || isBlank(nextPageToken)) {
                            break;
                        }
                    } else {
                        startAt += 50;
                        Object totalObj = body.get("total");
                        int total = totalObj instanceof Number n ? n.intValue() : collected.size();
                        if (collected.size() >= total) {
                            break;
                        }
                    }
                }
                return collected;
            } catch (HttpStatusCodeException ex) {
                if (ex.getStatusCode() == HttpStatus.NOT_FOUND || ex.getStatusCode() == HttpStatus.GONE) {
                    continue;
                }
                throw translateJiraHttpException(ex, "Failed to fetch issues from Jira");
            }
        }
        return List.of();
    }

    private Map<String, Object> getForMap(String url, String authHeader) {
        return restClient.get()
                .uri(java.net.URI.create(url))
                .header(HttpHeaders.AUTHORIZATION, authHeader)
                .header(HttpHeaders.ACCEPT, "application/json")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    private List<Map<String, Object>> getForList(String url, String authHeader) {
        List<Map<String, Object>> body = restClient.get()
                .uri(java.net.URI.create(url))
                .header(HttpHeaders.AUTHORIZATION, authHeader)
                .header(HttpHeaders.ACCEPT, "application/json")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        return body != null ? body : List.of();
    }

    private Map<String, Object> postForMap(String url, String authHeader, Map<String, Object> payload) {
        return restClient.post()
                .uri(java.net.URI.create(url))
                .header(HttpHeaders.AUTHORIZATION, authHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.ACCEPT, "application/json")
                .body(payload)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    private CustomException translateJiraHttpException(HttpStatusCodeException ex, String fallbackMessage) {
        int code = ex.getStatusCode().value();
        String responseBody = ex.getResponseBodyAsString();
        if (responseBody != null && responseBody.toLowerCase().contains("scope does not match")) {
            return new CustomException(
                    "Your Atlassian API token is missing Jira read scopes (\"scope does not match\"). "
                            + "Create a classic unscoped Atlassian API token or enable Jira scopes (read:jira-work, read:jira-user).",
                    HttpStatus.UNAUTHORIZED
            );
        }
        if (code == 401 || code == 403) {
            return new CustomException(
                    "Jira authentication failed (" + code + "). Check your Atlassian email and API token.",
                    HttpStatus.UNAUTHORIZED
            );
        }
        if (code == 404) {
            return new CustomException(
                    "Jira project was not found (404). Verify the Jira Project ID / Key, Site URL, and project permissions.",
                    HttpStatus.NOT_FOUND
            );
        }
        String detail = (responseBody != null && !responseBody.isBlank())
                ? " - " + responseBody.substring(0, Math.min(200, responseBody.length()))
                : "";
        return new CustomException(fallbackMessage + " (HTTP " + code + ")" + detail);
    }

    private Users resolveProjectLead(Long requestedLeadId, Map<String, Object> jiraLeadMap, Users fallbackManager) {
        if (requestedLeadId != null) {
            return userRepository.findById(requestedLeadId)
                    .orElseThrow(() -> new CustomException("Selected Team Lead user not found"));
        }
        Users matched = resolveMatchedUser(jiraLeadMap, null);
        if (matched != null) {
            return matched;
        }
        return userRepository.findAll().stream()
                .filter(u -> u.getRoles() != null && u.getRoles().getRoleName() != null
                        && u.getRoles().getRoleName().toUpperCase().contains("LEAD"))
                .findFirst()
                .orElse(fallbackManager);
    }

    private Users resolveMatchedUser(Map<String, Object> jiraUserMap, Users fallbackUser) {
        if (jiraUserMap != null && !jiraUserMap.isEmpty()) {
            Users matched = null;
            String email = asString(jiraUserMap.get("emailAddress"));
            if (!isBlank(email)) {
                matched = userRepository.findFirstByEmail(email)
                        .or(() -> userRepository.findFirstByUsername(email))
                        .orElse(null);
            }
            if (matched == null) {
                String displayName = asString(jiraUserMap.get("displayName"));
                if (!isBlank(displayName)) {
                    matched = userRepository.findFirstByUsername(displayName)
                            .or(() -> userRepository.findAll().stream()
                                    .filter(u -> displayName.equalsIgnoreCase(
                                            ((u.getFirstName() != null ? u.getFirstName() : "") + " " + (u.getLastName() != null ? u.getLastName() : "")).trim()))
                                    .findFirst())
                            .orElse(null);
                }
            }
            if (matched != null) {
                String avatarUrl = extractAvatarUrl(asMap(jiraUserMap.get("avatarUrls")));
                if (!isBlank(avatarUrl) && !avatarUrl.equals(matched.getAvatarUrl())) {
                    matched.setAvatarUrl(truncate(avatarUrl, 500));
                    matched = userRepository.save(matched);
                }
                return matched;
            }
        }
        return fallbackUser;
    }

    private Categories resolveOrCreateCategory(String rawName, Users actor) {
        String name = firstNonBlank(rawName, "Jira Synced");
        return categoriesRepository.findAll().stream()
                .filter(c -> c.getCategoryName() != null && c.getCategoryName().equalsIgnoreCase(name))
                .findFirst()
                .orElseGet(() -> {
                    Categories category = new Categories();
                    category.setCategoryName(name);
                    category.setCreatedBy(actor);
                    return categoriesRepository.save(category);
                });
    }

    private ProjectTypes resolveOrCreateProjectType(String rawName, Users actor) {
        String name = capitalize(firstNonBlank(rawName, "Software"));
        return projectTypeRepository.findAll().stream()
                .filter(t -> t.getTypeName() != null && t.getTypeName().equalsIgnoreCase(name))
                .findFirst()
                .orElseGet(() -> {
                    ProjectTypes type = new ProjectTypes();
                    type.setTypeName(name);
                    type.setCreatedBy(actor);
                    return projectTypeRepository.save(type);
                });
    }

    private Template resolveOrCreateTemplate(String rawStyle, Users actor) {
        String name = "classic".equalsIgnoreCase(rawStyle) ? "Scrum" : capitalize(firstNonBlank(rawStyle, "Kanban"));
        return templateRepository.findAll().stream()
                .filter(t -> t.getTemplateName() != null && t.getTemplateName().equalsIgnoreCase(name))
                .findFirst()
                .orElseGet(() -> templateRepository.findAll().stream().findFirst().orElseGet(() -> {
                    Template template = new Template();
                    template.setTemplateName(name);
                    template.setCreatedBy(actor);
                    return templateRepository.save(template);
                }));
    }

    private Stages resolveOrCreateStage(String name, boolean workflowStage, Users actor) {
        return stagesRepository.findAll().stream()
                .filter(s -> s.getStagesName() != null && s.getStagesName().equalsIgnoreCase(name))
                .findFirst()
                .map(existing -> {
                    if (workflowStage && !existing.isTypes()) {
                        existing.setTypes(true);
                        return stagesRepository.save(existing);
                    }
                    return existing;
                })
                .orElseGet(() -> {
                    Stages stage = new Stages();
                    stage.setStagesName(name);
                    stage.setTypes(workflowStage);
                    stage.setStatus(true);
                    stage.setCreatedBy(actor);
                    return stagesRepository.save(stage);
                });
    }

    private Priority resolveOrCreatePriority(String name, Users actor) {
        return priorityRepository.findAll().stream()
                .filter(p -> p.getPriority() != null && p.getPriority().equalsIgnoreCase(name))
                .findFirst()
                .orElseGet(() -> {
                    Priority priority = new Priority();
                    priority.setPriority(name);
                    priority.setCreatedBy(actor);
                    return priorityRepository.save(priority);
                });
    }

    private Permissions resolveOrCreateDefaultPermission(Users actor) {
        return permissionRepository.findAll().stream()
                .findFirst()
                .orElseGet(() -> {
                    Permissions permission = new Permissions();
                    permission.setPermissions("DEFAULT");
                    permission.setCreatedBy(actor);
                    return permissionRepository.save(permission);
                });
    }

    private static String buildAuthorizationHeader(String email, String apiToken) {
        if (!isBlank(email)) {
            String raw = email.trim() + ":" + apiToken.trim();
            return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
        }
        return "Bearer " + apiToken.trim();
    }

    private static String extractProjectKeyOrId(String input) {
        if (isBlank(input)) {
            return null;
        }
        String trimmed = input.trim();
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("/projects/([A-Za-z0-9_-]+)")
                .matcher(trimmed);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return trimmed;
    }

    private static String extractSiteOriginFromUrl(String input) {
        if (isBlank(input) || !input.contains("://")) {
            return null;
        }
        try {
            java.net.URI uri = java.net.URI.create(input.trim());
            if (uri.getScheme() != null && uri.getHost() != null) {
                return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
            }
        } catch (Exception ignored) {
            // Not a URL
        }
        return null;
    }

    private static String normalizeSiteUrl(String url) {
        if (isBlank(url)) {
            return null;
        }
        String trimmed = url.trim();
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            trimmed = "https://" + trimmed;
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static String normalizeProjectKey(String rawKey) {
        if (isBlank(rawKey)) {
            return "JIRA";
        }
        String cleaned = rawKey.trim().toUpperCase().replaceAll("[^A-Z0-9]", "");
        if (cleaned.length() > 10) {
            return cleaned.substring(0, 10);
        }
        return cleaned.isEmpty() ? "JIRA" : cleaned;
    }

    private static String extractPlainText(Object descriptionObj) {
        if (descriptionObj == null) {
            return "";
        }
        if (descriptionObj instanceof String str) {
            return str.trim();
        }
        StringBuilder sb = new StringBuilder();
        collectAdfText(descriptionObj, sb);
        return sb.toString().trim();
    }

    private static void collectAdfText(Object node, StringBuilder sb) {
        if (node instanceof Map<?, ?> map) {
            String type = asString(map.get("type"));
            Object text = map.get("text");
            if (text != null) {
                sb.append(text);
            } else if ("mention".equals(type)) {
                Map<String, Object> attrs = asMap(map.get("attrs"));
                String mentionText = asString(attrs.get("text"));
                if (!isBlank(mentionText)) {
                    sb.append(mentionText);
                }
            }
            Object content = map.get("content");
            if (content instanceof List<?> children) {
                for (Object child : children) {
                    collectAdfText(child, sb);
                }
                if ("paragraph".equals(type) || "heading".equals(type) || "listItem".equals(type)) {
                    sb.append("\n");
                }
            }
        } else if (node instanceof List<?> list) {
            for (Object item : list) {
                collectAdfText(item, sb);
            }
        }
    }

    private static String extractAvatarUrl(Map<String, Object> avatarUrls) {
        if (avatarUrls == null || avatarUrls.isEmpty()) {
            return null;
        }
        return firstNonBlank(
                asString(avatarUrls.get("48x48")),
                asString(avatarUrls.get("32x32")),
                asString(avatarUrls.get("24x24")),
                asString(avatarUrls.get("16x16"))
        );
    }

    private static String extractReplyTargetAuthor(String statement) {
        if (isBlank(statement)) {
            return null;
        }
        java.util.regex.Matcher replyMatcher = java.util.regex.Pattern
                .compile("(?i)^replying to\\s+([^:\\n]+):")
                .matcher(statement.trim());
        if (replyMatcher.find()) {
            return replyMatcher.group(1).trim();
        }
        return null;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
    }

    private static String extractComponentNames(Object componentsObj) {
        if (!(componentsObj instanceof List<?> list) || list.isEmpty()) {
            return "";
        }
        return list.stream()
                .map(JiraSyncService::asMap)
                .map(m -> asString(m.get("name")))
                .filter(name -> !isBlank(name))
                .collect(Collectors.joining(", "));
    }

    private static long parseStoryPoints(Object value) {
        if (value instanceof Number num) {
            return Math.round(num.doubleValue());
        }
        if (value != null) {
            try {
                return Math.round(Double.parseDouble(String.valueOf(value).trim()));
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }
        return 0L;
    }

    private static Date parseSqlDate(String dateStr) {
        if (isBlank(dateStr)) {
            return null;
        }
        try {
            return Date.valueOf(LocalDate.parse(dateStr.trim().substring(0, 10)));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Long parseLong(Object value) {
        if (value == null) {
            return null;
        }
        try {
            String str = String.valueOf(value).trim();
            return str.isEmpty() ? null : Long.parseLong(str);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String extractNestedName(Map<String, Object> map, String key) {
        return map != null ? asString(map.get(key)) : null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object obj) {
        if (obj instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Collections.emptyMap();
    }

    private static String asString(Object obj) {
        return obj != null ? String.valueOf(obj).trim() : null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String firstNonBlank(String... values) {
        for (String val : values) {
            if (!isBlank(val)) {
                return val.trim();
            }
        }
        return null;
    }

    private static String capitalize(String value) {
        if (isBlank(value)) {
            return value;
        }
        String lower = value.trim().toLowerCase();
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
