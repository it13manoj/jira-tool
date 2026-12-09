package com.prakalpa.api.services;

import com.prakalpa.api.interfacedto.TasksInfo;
import com.prakalpa.api.models.*;
import com.prakalpa.api.repository.AssignRepository;
import com.prakalpa.api.repository.TaskReposigory;
import org.springframework.beans.factory.annotation.Autowired;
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

    @Override
    @Transactional
    public Tasks create(Tasks tasks) {
        if (tasks.getStages() != null && tasks.getStages().getId() != null) {
            stageServices.findOne(tasks.getStages().getId()).ifPresent(tasks::setStages);
        }
        if (tasks.getStages() == null || tasks.getStages().getId() == null) {
            stageServices.findAll().stream().findFirst().ifPresent(tasks::setStages);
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

        return taskReposigory.save(tasks); // Return the saved Tasks object
    }

    @Override
    public List<Tasks> findAll() {
        return taskReposigory.findAll();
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
        for (Tasks t : taskReposigory.findByCreatedByOrAssignTo(loggedInUser, loggedInUser)) {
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

    public void changeState(Stages Stage, Long Id){
        Optional<Stages> stages = stageServices.findOne(Stage.getId());
        Optional<Tasks> tasks = taskReposigory.findById(Id);
        if(tasks.isPresent()) {
            Tasks tasks1 = tasks.get();
            if(stages.isPresent()) tasks1.setStages(stages.get());
            taskReposigory.save(tasks1);
        }
    }
}
