package com.prakalpa.api.services;

import com.prakalpa.api.config.RoleConstants;
import com.prakalpa.api.interfacedto.TasksInfo;
import com.prakalpa.api.models.*;
import com.prakalpa.api.repository.AssignRepository;
import com.prakalpa.api.repository.CommentsRepository;
import com.prakalpa.api.repository.ImagesRepository;
import com.prakalpa.api.repository.TaskReposigory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class TaskServices implements TasksInfo {
    @Autowired
    private TaskReposigory taskReposigory;

    @Autowired
    private AuthUserService authUserService;

    @Autowired
    private StageServices stageServices;

    @Autowired
    private PriorityServices priorityServices;

    @Autowired
    private PermissionServices permissionServices;

    @Autowired
    private ProjectsServices projectsServices;

    @Autowired
    private UserServices userServices;

    @Autowired
    private AssignRepository assignRepository;

    @Autowired
    private CommentsRepository commentsRepository;

    @Autowired
    private ImagesRepository imagesRepository;

    @Autowired(required = false)
    private JiraSyncService jiraSyncService;

    @Override
    @Transactional
    public Tasks create(Tasks tasks) {
        if (tasks.getStages() != null && tasks.getStages().getId() != null) {
            stageServices.findOne(tasks.getStages().getId()).ifPresent(tasks::setStages);
        }
        if (tasks.getStages() == null || tasks.getStages().getId() == null) {
            stageServices.getStages().stream().findFirst()
                    .or(() -> stageServices.findAll().stream().findFirst())
                    .ifPresent(tasks::setStages);
        }
        if (tasks.getPriority() != null && tasks.getPriority().getId() != null) {
            priorityServices.findOne(tasks.getPriority().getId()).ifPresent(tasks::setPriority);
        }
        if (tasks.getPriority() == null || tasks.getPriority().getId() == null) {
            priorityServices.findAll().stream().findFirst().ifPresent(tasks::setPriority);
        }
        if (tasks.getPermissions() != null && tasks.getPermissions().getId() != null) {
            permissionServices.findOne(tasks.getPermissions().getId()).ifPresent(tasks::setPermissions);
        }
        if (tasks.getPermissions() == null || tasks.getPermissions().getId() == null) {
            permissionServices.findAll().stream().findFirst().ifPresent(tasks::setPermissions);
        }
        if (tasks.getProjects() != null && tasks.getProjects().getId() != null) {
            projectsServices.findOne(tasks.getProjects().getId()).ifPresent(tasks::setProjects);
        }
        if (tasks.getAssignTo() != null && tasks.getAssignTo().getId() != null) {
            userServices.findOne(tasks.getAssignTo().getId()).ifPresent(tasks::setAssignTo);
        }
        Users loggedInUser = authUserService.getLoggedInUser();
        if (tasks.getAssignTo() == null || tasks.getAssignTo().getId() == null) {
            tasks.setAssignTo(loggedInUser);
        }
        tasks.setCreatedBy(loggedInUser);

        Tasks saved = taskReposigory.save(tasks);
        if (jiraSyncService != null) {
            jiraSyncService.pushNewTaskToJira(saved);
        }
        return saved;
    }

    @Override
    public List<Tasks> findAll() {
        return taskReposigory.findAll();
    }

    public List<Tasks> findVisibleTasks(Authentication authentication) {
        if (RoleConstants.hasAnyRole(authentication, RoleConstants.MANAGER_ROLES)) {
            return taskReposigory.findAll();
        }
        Users loggedInUser = authUserService.getLoggedInUser();
        Map<Long, Tasks> uniqueTasks = new LinkedHashMap<>();

        if (RoleConstants.hasAnyRole(authentication, RoleConstants.LEAD_ROLES)) {
            for (Tasks t : taskReposigory.findByProjects_Leads(loggedInUser)) {
                if (t != null && t.getId() != null) {
                    uniqueTasks.put(t.getId(), t);
                }
            }
            for (Tasks t : taskReposigory.findByCreatedByOrAssignTo(loggedInUser, loggedInUser)) {
                if (t != null && t.getId() != null) {
                    uniqueTasks.putIfAbsent(t.getId(), t);
                }
            }
        } else {
            // Developers only see tasks assigned to them
            for (Tasks t : taskReposigory.findByAssignTo(loggedInUser)) {
                if (t != null && t.getId() != null) {
                    uniqueTasks.put(t.getId(), t);
                }
            }
        }

        for (Assigns assign : assignRepository.findByAssignTo(loggedInUser)) {
            Tasks t = assign.getTasks();
            if (t != null && t.getId() != null) {
                uniqueTasks.putIfAbsent(t.getId(), t);
            }
        }
        return new ArrayList<>(uniqueTasks.values());
    }

    public boolean canAccessTask(Tasks task, Authentication authentication) {
        if (task == null) {
            return false;
        }
        if (RoleConstants.hasAnyRole(authentication, RoleConstants.MANAGER_ROLES)) {
            return true;
        }
        Users loggedInUser = authUserService.getLoggedInUser();
        if (loggedInUser == null || loggedInUser.getId() == null) {
            return false;
        }
        if (task.getAssignTo() != null && loggedInUser.getId().equals(task.getAssignTo().getId())) {
            return true;
        }
        if (RoleConstants.hasAnyRole(authentication, RoleConstants.LEAD_ROLES)) {
            if (task.getCreatedBy() != null && loggedInUser.getId().equals(task.getCreatedBy().getId())) {
                return true;
            }
            if (task.getProjects() != null && task.getProjects().getLeads() != null
                    && loggedInUser.getId().equals(task.getProjects().getLeads().getId())) {
                return true;
            }
        }
        return assignRepository.findByAssignTo(loggedInUser).stream()
                .anyMatch(a -> a.getTasks() != null && task.getId().equals(a.getTasks().getId()));
    }

    public boolean canLeadManageProject(Projects project, Authentication authentication) {
        if (RoleConstants.hasAnyRole(authentication, RoleConstants.MANAGER_ROLES)) {
            return true;
        }
        if (project == null || project.getLeads() == null) {
            return false;
        }
        Users loggedInUser = authUserService.getLoggedInUser();
        return loggedInUser != null && loggedInUser.getId().equals(project.getLeads().getId());
    }

    @Override
    public Optional<Tasks> findOne(Long id) {
        return taskReposigory.findById(id);
    }

    @Override
    public Tasks findById(Long id) {
        return taskReposigory.findById(id).orElse(null);
    }

    public List<Tasks> AssignTask() {
        Users loggedInUser = authUserService.getLoggedInUser();
        Map<Long, Tasks> uniqueTasks = new LinkedHashMap<>();
        for (Tasks t : taskReposigory.findByAssignTo(loggedInUser)) {
            if (t != null && t.getId() != null) {
                uniqueTasks.put(t.getId(), t);
            }
        }
        for (Assigns assign : assignRepository.findByAssignTo(loggedInUser)) {
            Tasks t = assign.getTasks();
            if (t != null && t.getId() != null) {
                uniqueTasks.putIfAbsent(t.getId(), t);
            }
        }
        return new ArrayList<>(uniqueTasks.values());
    }

    @Transactional
    public Tasks changeState(Stages stage, Long id) {
        Tasks task = taskReposigory.findById(id).orElse(null);
        if (task == null) {
            return null;
        }
        Optional<Stages> resolved = Optional.empty();
        if (stage != null && stage.getId() != null) {
            resolved = stageServices.findOne(stage.getId());
        } else if (stage != null && stage.getStagesName() != null && !stage.getStagesName().isBlank()) {
            resolved = stageServices.findByName(stage.getStagesName());
        }
        resolved.ifPresent(task::setStages);
        Tasks updated = taskReposigory.save(task);
        if (jiraSyncService != null && updated.getStages() != null) {
            jiraSyncService.pushTaskTransitionToJira(updated, updated.getStages().getStagesName());
        }
        return updated;
    }

    @Transactional
    public Tasks assignDeveloper(Long taskId, Long userId) {
        Tasks task = taskReposigory.findById(taskId).orElse(null);
        if (task == null) {
            return null;
        }
        Users developer = userServices.findOne(userId)
                .orElseThrow(() -> new IllegalArgumentException("Developer user not found"));
        task.setAssignTo(developer);
        return taskReposigory.save(task);
    }

    @Transactional
    public void deleteTask(Long taskId) {
        Tasks task = taskReposigory.findById(taskId)
                .orElseThrow(() -> new IllegalArgumentException("Task not found"));
        commentsRepository.deleteAll(commentsRepository.findByTasks_Id(taskId));
        imagesRepository.deleteAll(imagesRepository.findByTasks_Id(taskId));
        assignRepository.findAll().stream()
                .filter(a -> a.getTasks() != null && taskId.equals(a.getTasks().getId()))
                .forEach(assignRepository::delete);
        taskReposigory.delete(task);
    }
}
