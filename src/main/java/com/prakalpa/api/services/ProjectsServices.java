package com.prakalpa.api.services;

import com.prakalpa.api.config.RoleConstants;
import com.prakalpa.api.interfacedto.ProjectsInfo;
import com.prakalpa.api.models.*;
import com.prakalpa.api.repository.AssignRepository;
import com.prakalpa.api.repository.CommentsRepository;
import com.prakalpa.api.repository.ImagesRepository;
import com.prakalpa.api.repository.ProjectRepository;
import com.prakalpa.api.repository.TaskReposigory;
import com.prakalpa.api.utils.CustomException;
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
public class ProjectsServices implements ProjectsInfo {
    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private AuthUserService authUserService;

    @Autowired
    private CategoriesServices categoriesServices;

    @Autowired
    private ProjectTypeServices projectTypeServices;

    @Autowired
    private TemplateServices templateServices;

    @Autowired
    private StageServices stageServices;

    @Autowired
    private UserServices userServices;

    @Autowired
    private TaskReposigory taskReposigory;

    @Autowired
    private AssignRepository assignRepository;

    @Autowired
    private CommentsRepository commentsRepository;

    @Autowired
    private ImagesRepository imagesRepository;

    @Override
    @Transactional
    public void create(Projects projects) {
        saveProject(projects);
    }

    @Transactional
    public Projects saveProject(Projects projects) {
        resolveProjectRelations(projects, projects);
        if (projects.getCreatedBy() == null) {
            projects.setCreatedBy(authUserService.getLoggedInUser());
        }
        return projectRepository.save(projects);
    }

    @Transactional
    public Projects updateProject(Long id, Projects incoming) {
        Projects existing = projectRepository.findById(id)
                .orElseThrow(() -> new CustomException("Project not found"));
        if (incoming.getProjectName() != null) {
            existing.setProjectName(incoming.getProjectName());
        }
        if (incoming.getProjectKey() != null) {
            existing.setProjectKey(incoming.getProjectKey());
        }
        if (incoming.getDescription() != null) {
            existing.setDescription(incoming.getDescription());
        }
        existing.setAccessLevel(incoming.isAccessLevel());
        if (incoming.getStatus() != null) {
            existing.setStatus(incoming.getStatus());
        }
        resolveProjectRelations(existing, incoming);
        return projectRepository.save(existing);
    }

    @Transactional
    public Projects assignLead(Long projectId, Long leadUserId) {
        Projects existing = projectRepository.findById(projectId)
                .orElseThrow(() -> new CustomException("Project not found"));
        Users leadUser = userServices.findOne(leadUserId)
                .orElseThrow(() -> new CustomException("Lead user not found"));
        existing.setLeads(leadUser);
        existing.setAssignee(leadUser.getUsername());
        return projectRepository.save(existing);
    }

    @Transactional
    public void deleteProject(Long id) {
        Projects existing = projectRepository.findById(id)
                .orElseThrow(() -> new CustomException("Project not found"));

        List<Tasks> projectTasks = taskReposigory.findByProjects_Id(id);
        for (Tasks task : projectTasks) {
            if (task.getId() != null) {
                commentsRepository.deleteAll(commentsRepository.findByTasks_Id(task.getId()));
                imagesRepository.deleteAll(imagesRepository.findByTasks_Id(task.getId()));
            }
        }
        assignRepository.findAll().stream()
                .filter(a -> (a.getProjects() != null && id.equals(a.getProjects().getId()))
                        || (a.getTasks() != null && a.getTasks().getProjects() != null && id.equals(a.getTasks().getProjects().getId())))
                .forEach(assignRepository::delete);
        taskReposigory.deleteAll(projectTasks);
        projectRepository.delete(existing);
    }

    public List<Projects> findVisibleProjects(Authentication authentication) {
        if (RoleConstants.hasAnyRole(authentication, RoleConstants.MANAGER_ROLES)) {
            return projectRepository.findAll();
        }
        Users loggedInUser = authUserService.getLoggedInUser();
        Map<Long, Projects> visible = new LinkedHashMap<>();

        if (RoleConstants.hasAnyRole(authentication, RoleConstants.LEAD_ROLES)) {
            for (Projects p : projectRepository.findByLeads(loggedInUser)) {
                if (p != null && p.getId() != null) {
                    visible.put(p.getId(), p);
                }
            }
            for (Projects p : projectRepository.findByCreatedBy(loggedInUser)) {
                if (p != null && p.getId() != null) {
                    visible.putIfAbsent(p.getId(), p);
                }
            }
        }

        for (Tasks t : taskReposigory.findByAssignTo(loggedInUser)) {
            if (t != null && t.getProjects() != null && t.getProjects().getId() != null) {
                visible.putIfAbsent(t.getProjects().getId(), t.getProjects());
            }
        }
        for (Assigns a : assignRepository.findByAssignTo(loggedInUser)) {
            if (a.getProjects() != null && a.getProjects().getId() != null) {
                visible.putIfAbsent(a.getProjects().getId(), a.getProjects());
            }
            if (a.getTasks() != null && a.getTasks().getProjects() != null && a.getTasks().getProjects().getId() != null) {
                visible.putIfAbsent(a.getTasks().getProjects().getId(), a.getTasks().getProjects());
            }
        }
        return new ArrayList<>(visible.values());
    }

    private void resolveProjectRelations(Projects target, Projects source) {
        if (source.getTemplate() != null && source.getTemplate().getId() != null) {
            target.setTemplate(templateServices.findOne(source.getTemplate().getId())
                    .orElseThrow(() -> new CustomException("Template not found")));
        } else if (target.getTemplate() == null) {
            target.setTemplate(templateServices.findAll().stream().findFirst()
                    .orElseThrow(() -> new CustomException("Template not found")));
        }

        if (source.getProjectTypes() != null && source.getProjectTypes().getId() != null) {
            target.setProjectTypes(projectTypeServices.findOne(source.getProjectTypes().getId())
                    .orElseThrow(() -> new CustomException("Project Type not found")));
        } else if (target.getProjectTypes() == null) {
            target.setProjectTypes(projectTypeServices.findAll().stream().findFirst()
                    .orElseThrow(() -> new CustomException("Project Type not found")));
        }

        if (source.getCategories() != null && source.getCategories().getId() != null) {
            target.setCategories(categoriesServices.findOne(source.getCategories().getId())
                    .orElseThrow(() -> new CustomException("Categories not found")));
        } else if (target.getCategories() == null) {
            target.setCategories(categoriesServices.findAll().stream().findFirst()
                    .orElseThrow(() -> new CustomException("Categories not found")));
        }

        if (source.getStages() != null && source.getStages().getId() != null) {
            target.setStages(stageServices.findOne(source.getStages().getId())
                    .orElseThrow(() -> new CustomException("Stage not found")));
        } else if (target.getStages() == null) {
            target.setStages(stageServices.findAll().stream().findFirst()
                    .orElseThrow(() -> new CustomException("Stage not found")));
        }

        if (source.getLeads() != null && source.getLeads().getId() != null) {
            Users leadUser = userServices.findOne(source.getLeads().getId())
                    .orElseThrow(() -> new CustomException("Lead not found"));
            target.setLeads(leadUser);
            if (source.getAssignee() == null || source.getAssignee().isBlank() || "project_lead".equalsIgnoreCase(source.getAssignee())) {
                target.setAssignee(leadUser.getUsername());
            } else {
                target.setAssignee(source.getAssignee());
            }
        } else if (target.getLeads() == null) {
            throw new CustomException("Lead not found");
        } else if (source.getAssignee() != null && !source.getAssignee().isBlank()) {
            target.setAssignee(source.getAssignee());
        }
    }

    @Override
    public List<Projects> findAll() {
        return projectRepository.findAll();
    }

    @Override
    public Optional<Projects> findOne(Long id) {
        return projectRepository.findById(id);
    }
}
