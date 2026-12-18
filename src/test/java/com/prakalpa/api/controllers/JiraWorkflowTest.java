package com.prakalpa.api.controllers;

import com.prakalpa.api.config.RoleConstants;
import com.prakalpa.api.models.Comments;
import com.prakalpa.api.models.Projects;
import com.prakalpa.api.models.Stages;
import com.prakalpa.api.models.Tasks;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.services.CommentsServices;
import com.prakalpa.api.services.ProjectsServices;
import com.prakalpa.api.services.StageServices;
import com.prakalpa.api.services.TaskServices;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JiraWorkflowTest {

    @Mock
    private TaskServices taskServices;

    @Mock
    private ProjectsServices projectsServices;

    @Mock
    private StageServices stageServices;

    @Mock
    private CommentsServices commentsServices;

    private TaskController taskController;
    private CommentsController commentsController;

    @BeforeEach
    void setUp() {
        taskController = new TaskController();
        ReflectionTestUtils.setField(taskController, "taskServices", taskServices);
        ReflectionTestUtils.setField(taskController, "projectsServices", projectsServices);
        ReflectionTestUtils.setField(taskController, "stageServices", stageServices);

        commentsController = new CommentsController();
        ReflectionTestUtils.setField(commentsController, "commentsServices", commentsServices);
        ReflectionTestUtils.setField(commentsController, "taskServices", taskServices);
    }

    @Test
    void onlyLeadHasStageCreationAnnotation() throws NoSuchMethodException {
        PreAuthorize stageCreateAuth = StageController.class
                .getMethod("create", Stages.class)
                .getAnnotation(PreAuthorize.class);
        assertNotNull(stageCreateAuth);
        assertEquals(RoleConstants.HAS_LEAD_ACCESS, stageCreateAuth.value());

        PreAuthorize projectCreateAuth = ProjectController.class
                .getMethod("create", Projects.class)
                .getAnnotation(PreAuthorize.class);
        assertNotNull(projectCreateAuth);
        assertEquals(RoleConstants.HAS_MANAGER_ACCESS, projectCreateAuth.value());
    }

    @Test
    void leadCanCreateTaskForAssignedProjectButBlockedOnOtherLeadsProject() {
        Authentication leadAuth = new UsernamePasswordAuthenticationToken(
                "lead@example.com", null, List.of(new SimpleGrantedAuthority("ROLE_TEAMLEAD"))
        );

        Projects ownProject = new Projects();
        ownProject.setId(10L);
        Projects otherProject = new Projects();
        otherProject.setId(20L);

        when(projectsServices.findOne(10L)).thenReturn(Optional.of(ownProject));
        when(projectsServices.findOne(20L)).thenReturn(Optional.of(otherProject));
        when(taskServices.canLeadManageProject(ownProject, leadAuth)).thenReturn(true);
        when(taskServices.canLeadManageProject(otherProject, leadAuth)).thenReturn(false);
        when(taskServices.create(any(Tasks.class))).thenAnswer(inv -> {
            Tasks t = inv.getArgument(0);
            t.setId(100L);
            return t;
        });

        ResponseEntity<?> forbidden = taskController.create(
                Map.of("projects", Map.of("id", 20), "Summary", "Unauthorized task"),
                leadAuth
        );
        assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode());

        ResponseEntity<?> created = taskController.create(
                Map.of("projects", Map.of("id", 10), "Summary", "Build API", "assignTo", Map.of("id", 5)),
                leadAuth
        );
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        assertInstanceOf(Tasks.class, created.getBody());
        assertEquals(100L, ((Tasks) created.getBody()).getId());
    }

    @Test
    void developerCanUpdateStatusAndCommentOnlyOnAssignedTask() {
        Authentication devAuth = new UsernamePasswordAuthenticationToken(
                "dev@example.com", null, List.of(new SimpleGrantedAuthority("ROLE_DEVELOPER"))
        );

        Tasks assignedTask = new Tasks();
        assignedTask.setId(50L);
        Tasks unassignedTask = new Tasks();
        unassignedTask.setId(51L);

        Stages inProgress = new Stages();
        inProgress.setId(3L);
        inProgress.setStagesName("In Progress");

        when(taskServices.findById(50L)).thenReturn(assignedTask);
        when(taskServices.findById(51L)).thenReturn(unassignedTask);
        when(taskServices.canAccessTask(assignedTask, devAuth)).thenReturn(true);
        when(taskServices.canAccessTask(unassignedTask, devAuth)).thenReturn(false);
        when(taskServices.changeState(any(Stages.class), eq(50L))).thenAnswer(inv -> {
            assignedTask.setStages(inProgress);
            return assignedTask;
        });

        ResponseEntity<?> blockedMove = taskController.changeStage(Map.of("id", 3), 51L, devAuth);
        assertEquals(HttpStatus.FORBIDDEN, blockedMove.getStatusCode());

        ResponseEntity<?> allowedMove = taskController.changeStage(Map.of("id", 3), 50L, devAuth);
        assertEquals(HttpStatus.OK, allowedMove.getStatusCode());

        Comments commentOnUnassigned = new Comments();
        commentOnUnassigned.setStatements("Should fail");
        commentOnUnassigned.setTasks(unassignedTask);
        assertEquals(HttpStatus.FORBIDDEN, commentsController.create(commentOnUnassigned, devAuth).getStatusCode());

        Comments commentOnAssigned = new Comments();
        commentOnAssigned.setStatements("Working on this task");
        commentOnAssigned.setTasks(assignedTask);
        assertEquals(HttpStatus.CREATED, commentsController.create(commentOnAssigned, devAuth).getStatusCode());
    }
}
