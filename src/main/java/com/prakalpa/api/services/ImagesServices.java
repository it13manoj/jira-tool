package com.prakalpa.api.services;

import com.prakalpa.api.interfacedto.ImagesInfo;
import com.prakalpa.api.models.Images;
import com.prakalpa.api.repository.ImagesRepository;
import com.prakalpa.api.repository.ProjectRepository;
import com.prakalpa.api.repository.TaskReposigory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class ImagesServices implements ImagesInfo {

    @Autowired
    private ImagesRepository imagesRepository;

    @Autowired
    private AuthUserService authUserService;

    @Autowired
    private TaskReposigory taskReposigory;

    @Autowired
    private ProjectRepository projectRepository;

    @Override
    @Transactional
    public void create(Images images) {
        saveImage(images);
    }

    @Transactional
    public Images saveImage(Images images) {
        images.setCreatedBy(authUserService.getLoggedInUser());
        images.setStatus(true);
        if (images.getTasks() != null && images.getTasks().getId() != null) {
            taskReposigory.findById(images.getTasks().getId()).ifPresent(task -> {
                images.setTasks(task);
                if (images.getProjects() == null && task.getProjects() != null) {
                    images.setProjects(task.getProjects());
                }
            });
        }
        if (images.getProjects() != null && images.getProjects().getId() != null) {
            projectRepository.findById(images.getProjects().getId()).ifPresent(images::setProjects);
        }
        return imagesRepository.save(images);
    }

    @Override
    public List<Images> findAll() {
        return imagesRepository.findAll();
    }

    public List<Images> findByTaskId(Long taskId) {
        return imagesRepository.findByTasks_Id(taskId);
    }

    @Override
    public Optional<Images> findOne(Long Id) {
        return imagesRepository.findById(Id);
    }

    @Override
    public Images findByid(Long Id) {
        return imagesRepository.findById(Id).orElse(null);
    }
}
