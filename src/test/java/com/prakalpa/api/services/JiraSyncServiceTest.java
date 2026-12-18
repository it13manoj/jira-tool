package com.prakalpa.api.services;

import com.prakalpa.api.models.*;
import com.prakalpa.api.repository.*;
import com.prakalpa.api.utils.CustomException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(MockitoExtension.class)
class JiraSyncServiceTest {

    @Mock
    private ProjectRepository projectRepository;
    @Mock
    private TaskReposigory taskReposigory;
    @Mock
    private CommentsRepository commentsRepository;
    @Mock
    private UserGitConfigRepository userGitConfigRepository;
    @Mock
    private CategoriesRepository categoriesRepository;
    @Mock
    private ProjectTypeRepository projectTypeRepository;
    @Mock
    private TemplateRepository templateRepository;
    @Mock
    private StagesRepository stagesRepository;
    @Mock
    private PriorityRepository priorityRepository;
    @Mock
    private PermissionRepository permissionRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AuthUserService authUserService;
    @Mock
    private GitTokenStorageService gitTokenStorageService;

    @InjectMocks
    private JiraSyncService jiraSyncService;

    @Test
    void syncProjectByIdImportsProjectStagesAndIssues() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        jiraSyncService.setRestClient(builder.build());

        Users manager = new Users();
        manager.setId(1L);
        manager.setUsername("manager@company.com");
        Roles managerRole = new Roles(1L);
        managerRole.setRoleName("ROLE_WEBMANAGER");
        manager.setRoles(managerRole);

        Users lead = new Users();
        lead.setId(2L);
        lead.setUsername("lead@company.com");
        lead.setEmail("lead@company.com");
        Roles leadRole = new Roles(3L);
        leadRole.setRoleName("ROLE_TEAMLEAD");
        lead.setRoles(leadRole);

        when(authUserService.getLoggedInUser()).thenReturn(manager);
        when(gitTokenStorageService.getJiraConfig(1L)).thenReturn(Map.of());
        when(userRepository.findFirstByEmail("lead@company.com")).thenReturn(Optional.of(lead));
        when(userRepository.save(any(Users.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findFirstByEmail("dev@company.com")).thenReturn(Optional.empty());
        when(userRepository.findFirstByUsername("dev@company.com")).thenReturn(Optional.empty());
        when(userRepository.findFirstByUsername("Dev User")).thenReturn(Optional.empty());
        when(userRepository.findAll()).thenReturn(List.of(manager, lead));

        when(categoriesRepository.findAll()).thenReturn(List.of());
        when(categoriesRepository.save(any(Categories.class))).thenAnswer(inv -> {
            Categories c = inv.getArgument(0);
            c.setId(10L);
            return c;
        });

        when(projectTypeRepository.findAll()).thenReturn(List.of());
        when(projectTypeRepository.save(any(ProjectTypes.class))).thenAnswer(inv -> {
            ProjectTypes t = inv.getArgument(0);
            t.setId(11L);
            return t;
        });

        when(templateRepository.findAll()).thenReturn(List.of());
        when(templateRepository.save(any(Template.class))).thenAnswer(inv -> {
            Template t = inv.getArgument(0);
            t.setId(12L);
            return t;
        });

        Stages inProgressStage = new Stages();
        inProgressStage.setId(20L);
        inProgressStage.setStagesName("In Progress");
        inProgressStage.setTypes(true);

        when(stagesRepository.findAll()).thenReturn(List.of(inProgressStage));
        when(stagesRepository.save(any(Stages.class))).thenAnswer(inv -> {
            Stages s = inv.getArgument(0);
            s.setId(21L);
            return s;
        });

        when(priorityRepository.findAll()).thenReturn(List.of());
        when(priorityRepository.save(any(Priority.class))).thenAnswer(inv -> {
            Priority p = inv.getArgument(0);
            p.setId(30L);
            return p;
        });

        Permissions perm = new Permissions();
        perm.setId(1L);
        perm.setPermissions("DEFAULT");
        when(permissionRepository.findAll()).thenReturn(List.of(perm));

        when(projectRepository.findByJiraProjectId("10001")).thenReturn(Optional.empty());
        when(projectRepository.findByProjectKey("PAY")).thenReturn(Optional.empty());
        when(projectRepository.save(any(Projects.class))).thenAnswer(inv -> {
            Projects p = inv.getArgument(0);
            p.setId(50L);
            return p;
        });

        when(taskReposigory.findByJiraIssueId("20001")).thenReturn(Optional.empty());
        when(taskReposigory.findByJiraIssueKey("PAY-10")).thenReturn(Optional.empty());
        when(taskReposigory.save(any(Tasks.class))).thenAnswer(inv -> {
            Tasks t = inv.getArgument(0);
            t.setId(100L);
            return t;
        });

        Comments parentComment = new Comments();
        parentComment.setId(200L);
        parentComment.setJiraCommentId("30001");
        parentComment.setAuthorName("Lead User");

        when(commentsRepository.findByJiraCommentId("30001")).thenReturn(Optional.empty()).thenReturn(Optional.of(parentComment));
        when(commentsRepository.findByJiraCommentId("30002")).thenReturn(Optional.empty());
        when(commentsRepository.save(any(Comments.class))).thenAnswer(inv -> {
            Comments c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId("30001".equals(c.getJiraCommentId()) ? 200L : 201L);
            }
            return c;
        });

        server.expect(requestTo("https://acme.atlassian.net/rest/api/3/project/10001"))
                .andRespond(withSuccess("""
                        {
                          "id": "10001",
                          "key": "PAY",
                          "name": "Payments Portal",
                          "description": "Core payment APIs",
                          "projectTypeKey": "software",
                          "style": "classic",
                          "avatarUrls": { "48x48": "https://acme.atlassian.net/avatar/proj-48.png" },
                          "projectCategory": { "name": "FinTech" },
                          "lead": {
                            "emailAddress": "lead@company.com",
                            "displayName": "Lead User",
                            "avatarUrls": { "48x48": "https://acme.atlassian.net/avatar/lead-48.png" }
                          }
                        }
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://acme.atlassian.net/rest/api/3/project/10001/statuses"))
                .andRespond(withSuccess("""
                        [
                          {
                            "name": "Task",
                            "statuses": [
                              { "name": "To Do" },
                              { "name": "In Progress" }
                            ]
                          }
                        ]
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://acme.atlassian.net/rest/api/3/search/jql")))
                .andRespond(withSuccess("""
                        {
                          "issues": [
                            {
                              "id": "20001",
                              "key": "PAY-10",
                              "fields": {
                                "summary": "Implement Stripe webhook",
                                "description": {
                                  "type": "doc",
                                  "content": [
                                    {
                                      "type": "paragraph",
                                      "content": [ { "type": "text", "text": "Verify webhook signatures" } ]
                                    }
                                  ]
                                },
                                "status": { "name": "In Progress" },
                                "priority": { "name": "High" },
                                "assignee": { "emailAddress": "dev@company.com", "displayName": "Dev User" },
                                "duedate": "2026-12-30",
                                "components": [ { "name": "Backend API" } ],
                                "customfield_10016": 5
                              }
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://acme.atlassian.net/rest/api/3/issue/PAY-10/comment"))
                .andRespond(withSuccess("""
                        {
                          "comments": [
                            {
                              "id": "30001",
                              "body": {
                                "type": "doc",
                                "content": [
                                  { "type": "paragraph", "content": [ { "type": "text", "text": "Synced from Jira comment" } ] }
                                ]
                              },
                              "author": {
                                "emailAddress": "lead@company.com",
                                "displayName": "Lead User",
                                "avatarUrls": { "48x48": "https://acme.atlassian.net/avatar/lead-48.png" }
                              }
                            },
                            {
                              "id": "30002",
                              "parentId": "30001",
                              "body": {
                                "type": "doc",
                                "content": [
                                  { "type": "paragraph", "content": [ { "type": "text", "text": "Acknowledged, fixing now" } ] }
                                ]
                              },
                              "author": {
                                "displayName": "Dev User",
                                "avatarUrls": { "48x48": "https://acme.atlassian.net/avatar/dev-48.png" }
                              }
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        Map<String, Object> result = jiraSyncService.syncProject(Map.of(
                "jiraProjectId", "10001",
                "jiraSiteUrl", "acme.atlassian.net",
                "jiraEmail", "manager@company.com",
                "jiraApiToken", "atlassian-secret"
        ));

        server.verify();
        verify(gitTokenStorageService).saveJiraConfig(1L, "https://acme.atlassian.net", "manager@company.com", "atlassian-secret");
        assertEquals(1, result.get("syncedTasksCount"));
        assertEquals(1, result.get("createdTasksCount"));
        assertEquals(2, result.get("commentsSyncedCount"));
        assertEquals(2, result.get("stagesSynced"));
        verify(commentsRepository, times(2)).save(argThat(c -> {
            if ("30002".equals(c.getJiraCommentId())) {
                return "Dev User".equals(c.getAuthorName())
                        && "https://acme.atlassian.net/avatar/dev-48.png".equals(c.getAuthorAvatarUrl())
                        && Long.valueOf(200L).equals(c.getParentCommentId())
                        && "Lead User".equals(c.getReplyToAuthorName());
            }
            return "Lead User".equals(c.getAuthorName())
                    && "https://acme.atlassian.net/avatar/lead-48.png".equals(c.getAuthorAvatarUrl());
        }));

        Projects syncedProject = (Projects) result.get("project");
        assertEquals("Payments Portal", syncedProject.getProjectName());
        assertEquals("PAY", syncedProject.getProjectKey());
        assertEquals("10001", syncedProject.getJiraProjectId());
        assertEquals("https://acme.atlassian.net/avatar/proj-48.png", syncedProject.getAvatarUrl());
        assertEquals("https://acme.atlassian.net/avatar/lead-48.png", lead.getAvatarUrl());
        assertTrue(syncedProject.isSyncedFromJira());
        assertEquals(lead, syncedProject.getLeads());
    }

    @Test
    void syncProjectDetectsScopedTokenMissingJiraScopes() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        jiraSyncService.setRestClient(builder.build());

        Users manager = new Users();
        manager.setId(1L);
        when(authUserService.getLoggedInUser()).thenReturn(manager);
        when(gitTokenStorageService.getJiraConfig(1L)).thenReturn(Map.of());

        server.expect(requestTo("https://acme.atlassian.net/rest/api/3/project/KAN"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo("https://acme.atlassian.net/rest/api/3/myself"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo("https://acme.atlassian.net/_edge/tenant_info"))
                .andRespond(withSuccess("{\"cloudId\":\"cloud-123\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.atlassian.com/ex/jira/cloud-123/rest/api/3/project/KAN"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":401,\"message\":\"Unauthorized; scope does not match\"}"));

        CustomException ex = assertThrows(CustomException.class, () -> jiraSyncService.syncProject(Map.of(
                "jiraProjectId", "https://acme.atlassian.net/jira/software/projects/KAN/boards/1",
                "jiraSiteUrl", "https://acme.atlassian.net/",
                "jiraEmail", "manager@company.com",
                "jiraApiToken", "scoped-token"
        )));

        server.verify();
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatus());
        assertTrue(ex.getMessage().contains("missing Jira read scopes"));
    }

    @Test
    void pushNewTaskAndCommentToJiraStoresRemoteKeys() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        jiraSyncService.setRestClient(builder.build());

        Users manager = new Users();
        manager.setId(1L);

        Projects project = new Projects();
        project.setId(50L);
        project.setProjectKey("KAN");
        project.setJiraSiteUrl("https://acme.atlassian.net");
        project.setSyncedFromJira(true);
        project.setCreatedBy(manager);

        Tasks localTask = new Tasks();
        localTask.setId(101L);
        localTask.setProjects(project);
        localTask.setSummary("Add checkout validation");
        localTask.setDescription("Validate card fields");

        when(authUserService.getLoggedInUserId()).thenReturn(1L);
        when(gitTokenStorageService.getJiraConfig(1L)).thenReturn(Map.of(
                "jiraSiteUrl", "https://acme.atlassian.net",
                "jiraEmail", "manager@company.com",
                "jiraApiToken", "classic-token"
        ));
        when(taskReposigory.save(any(Tasks.class))).thenAnswer(inv -> inv.getArgument(0));
        when(commentsRepository.save(any(Comments.class))).thenAnswer(inv -> inv.getArgument(0));

        Comments localComment = new Comments();
        localComment.setId(205L);
        localComment.setTasks(localTask);
        localComment.setStatements("Verified on staging");

        server.expect(requestTo("https://acme.atlassian.net/rest/api/3/myself"))
                .andRespond(withSuccess("{\"accountId\":\"acc-1\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://acme.atlassian.net/rest/api/3/issue"))
                .andRespond(withSuccess("{\"id\":\"10055\",\"key\":\"KAN-3\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://acme.atlassian.net/rest/api/3/myself"))
                .andRespond(withSuccess("{\"accountId\":\"acc-1\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://acme.atlassian.net/rest/api/3/issue/KAN-3/comment"))
                .andRespond(withSuccess("{\"id\":\"40099\"}", MediaType.APPLICATION_JSON));

        jiraSyncService.pushNewTaskToJira(localTask);
        assertEquals("10055", localTask.getJiraIssueId());
        assertEquals("KAN-3", localTask.getJiraIssueKey());

        jiraSyncService.pushCommentToJira(localTask, localComment);
        assertEquals("40099", localComment.getJiraCommentId());
        server.verify();
    }

    @Test
    void saveJiraConfigAllowsUpdatingUrlAndEmailWhileKeepingExistingToken() {
        when(authUserService.getLoggedInUserId()).thenReturn(7L);
        when(gitTokenStorageService.getJiraConfig(7L)).thenReturn(Map.of(
                "jiraSiteUrl", "https://old.atlassian.net",
                "jiraEmail", "old@company.com",
                "hasJiraApiToken", true
        ));

        Map<String, Object> result = jiraSyncService.saveJiraConfigForCurrentUser(Map.of(
                "jiraSiteUrl", "new.atlassian.net/",
                "jiraEmail", "manager@company.com"
        ));

        verify(gitTokenStorageService).saveJiraConfig(7L, "https://new.atlassian.net", "manager@company.com", null);
        assertEquals("https://new.atlassian.net", result.get("jiraSiteUrl"));
        assertEquals("manager@company.com", result.get("jiraEmail"));
        assertEquals(true, result.get("hasApiToken"));
    }

    @Test
    void nonJiraProjectSkipsJiraPushCalls() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        jiraSyncService.setRestClient(builder.build());

        Projects manualProject = new Projects();
        manualProject.setId(90L);
        manualProject.setProjectKey("LOC");
        manualProject.setSyncedFromJira(false);

        Tasks manualTask = new Tasks();
        manualTask.setId(300L);
        manualTask.setProjects(manualProject);
        manualTask.setSummary("Local task");

        Comments manualComment = new Comments();
        manualComment.setId(400L);
        manualComment.setTasks(manualTask);
        manualComment.setStatements("Local comment");

        jiraSyncService.pushNewTaskToJira(manualTask);
        jiraSyncService.pushCommentToJira(manualTask, manualComment);
        jiraSyncService.pushTaskTransitionToJira(manualTask, "Done");

        server.verify();
        assertNull(manualTask.getJiraIssueKey());
        assertNull(manualComment.getJiraCommentId());
    }
}
