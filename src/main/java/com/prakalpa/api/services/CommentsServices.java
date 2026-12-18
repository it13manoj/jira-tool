package com.prakalpa.api.services;

import com.prakalpa.api.interfacedto.CommentsInfo;
import com.prakalpa.api.models.Comments;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.repository.CommentsRepository;
import com.prakalpa.api.repository.ProjectRepository;
import com.prakalpa.api.repository.TaskReposigory;
import com.prakalpa.api.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class CommentsServices implements CommentsInfo {

    @Autowired
    private CommentsRepository commentsRepository;

    @Autowired
    private AuthUserService authUserService;

    @Autowired
    private TaskReposigory taskReposigory;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired(required = false)
    private JiraSyncService jiraSyncService;

    @Override
    @Transactional
    public void create(Comments comments) {
        Users loggedInUser = authUserService.getLoggedInUser();
        comments.setCreatedBy(loggedInUser);
        if (comments.getAuthorName() == null || comments.getAuthorName().isBlank()) {
            String displayName = ((loggedInUser.getFirstName() != null ? loggedInUser.getFirstName() : "")
                    + " " + (loggedInUser.getLastName() != null ? loggedInUser.getLastName() : "")).trim();
            comments.setAuthorName(!displayName.isBlank() ? displayName : loggedInUser.getUsername());
        }
        if ((comments.getAuthorAvatarUrl() == null || comments.getAuthorAvatarUrl().isBlank())
                && loggedInUser.getAvatarUrl() != null && !loggedInUser.getAvatarUrl().isBlank()) {
            comments.setAuthorAvatarUrl(loggedInUser.getAvatarUrl());
        }
        if (comments.getParentCommentId() != null
                && (comments.getReplyToAuthorName() == null || comments.getReplyToAuthorName().isBlank())) {
            commentsRepository.findById(comments.getParentCommentId()).ifPresent(parent -> {
                String parentName = parent.getAuthorName();
                if ((parentName == null || parentName.isBlank()) && parent.getCreatedBy() != null) {
                    String fn = parent.getCreatedBy().getFirstName() != null ? parent.getCreatedBy().getFirstName() : "";
                    String ln = parent.getCreatedBy().getLastName() != null ? parent.getCreatedBy().getLastName() : "";
                    String combined = (fn + " " + ln).trim();
                    parentName = !combined.isBlank() ? combined : parent.getCreatedBy().getUsername();
                }
                if (parentName != null && !parentName.isBlank()) {
                    comments.setReplyToAuthorName(parentName);
                }
            });
        }
        if (comments.getTasks() != null && comments.getTasks().getId() != null) {
            taskReposigory.findById(comments.getTasks().getId()).ifPresent(task -> {
                comments.setTasks(task);
                if (comments.getProjects() == null && task.getProjects() != null) {
                    comments.setProjects(task.getProjects());
                }
                if (comments.getAssignTo() == null && task.getAssignTo() != null) {
                    comments.setAssignTo(task.getAssignTo());
                }
            });
        }
        if (comments.getProjects() != null && comments.getProjects().getId() != null) {
            projectRepository.findById(comments.getProjects().getId()).ifPresent(comments::setProjects);
        }
        if (comments.getAssignTo() != null && comments.getAssignTo().getId() != null) {
            userRepository.findById(comments.getAssignTo().getId()).ifPresent(comments::setAssignTo);
        }
        if (comments.getAssignTo() == null) {
            comments.setAssignTo(loggedInUser);
        }
        Comments saved = commentsRepository.save(comments);
        if (jiraSyncService != null && saved.getTasks() != null) {
            jiraSyncService.pushCommentToJira(saved.getTasks(), saved);
        }
    }

    @Override
    public List<Comments> findAll() {
        return commentsRepository.findAll();
    }

    public List<Comments> findByTaskId(Long taskId) {
        return commentsRepository.findByTasks_Id(taskId);
    }

    @Override
    public Optional<Comments> findOne(Long id) {
        return commentsRepository.findById(id);
    }

    @Override
    public Comments findById(Long id) {
        return commentsRepository.findById(id).orElse(null);
    }
}
