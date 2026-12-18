package com.prakalpa.api.services;

import com.prakalpa.api.interfacedto.AssignInfo;
import com.prakalpa.api.models.Assigns;
import com.prakalpa.api.models.Tasks;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.repository.AssignRepository;
import com.prakalpa.api.repository.ProjectRepository;
import com.prakalpa.api.repository.TaskReposigory;
import com.prakalpa.api.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class AssignServices implements AssignInfo {

    @Autowired
    private AssignRepository assignRepository;

    @Autowired
    private AuthUserService authUserService;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private TaskReposigory taskReposigory;

    @Autowired
    private UserRepository userRepository;

    @Override
    @Transactional
    public void create(Assigns assigns) {
        Users loggedInUser = authUserService.getLoggedInUser();
        assigns.setCreatedBy(loggedInUser);
        assigns.setStatus(true);

        if (assigns.getAssignTo() != null && assigns.getAssignTo().getId() != null) {
            userRepository.findById(assigns.getAssignTo().getId())
                    .ifPresent(assigns::setAssignTo);
        }
        if (assigns.getAssignTo() == null || assigns.getAssignTo().getId() == null) {
            throw new IllegalArgumentException("assignTo user is required");
        }

        if (assigns.getProjects() != null && assigns.getProjects().getId() != null) {
            projectRepository.findById(assigns.getProjects().getId())
                    .ifPresent(project -> {
                        if (assigns.getTasks() == null || assigns.getTasks().getId() == null) {
                            project.setLeads(assigns.getAssignTo());
                            project.setAssignee(assigns.getAssignTo().getUsername());
                            projectRepository.save(project);
                        }
                        assigns.setProjects(project);
                    });
        }

        if (assigns.getTasks() != null && assigns.getTasks().getId() != null) {
            Optional<Tasks> taskOpt = taskReposigory.findById(assigns.getTasks().getId());
            if (taskOpt.isPresent()) {
                Tasks task = taskOpt.get();
                task.setAssignTo(assigns.getAssignTo());
                taskReposigory.save(task);
                assigns.setTasks(task);
                if (assigns.getProjects() == null && task.getProjects() != null) {
                    assigns.setProjects(task.getProjects());
                }
            }
        }

        assignRepository.save(assigns);
    }

    @Override
    public List<Assigns> findAll() {
        return assignRepository.findAll();
    }

    @Override
    public Optional<Assigns> findOne(Long id) {
        return assignRepository.findById(id);
    }

    @Override
    public Assigns findById(Long id) {
        return assignRepository.findById(id).orElse(null);
    }
}
