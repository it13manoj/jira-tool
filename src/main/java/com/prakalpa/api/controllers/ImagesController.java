package com.prakalpa.api.controllers;

import com.prakalpa.api.models.Images;
import com.prakalpa.api.models.Tasks;
import com.prakalpa.api.services.ImagesServices;
import com.prakalpa.api.services.TaskServices;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/users/images")
public class ImagesController {

    @Autowired
    private ImagesServices imagesServices;

    @Autowired
    private TaskServices taskServices;

    @PostMapping(path = "/create")
    public ResponseEntity<?> create(@RequestBody Images images, Authentication authentication) {
        if (images.getImageUrl() == null || images.getImageUrl().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Attachment content is required"));
        }
        if (images.getTasks() != null && images.getTasks().getId() != null) {
            Tasks task = taskServices.findById(images.getTasks().getId());
            if (task == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Task not found"));
            }
            if (!taskServices.canAccessTask(task, authentication)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("message", "You can only attach files to tasks assigned to you"));
            }
        }
        Images saved = imagesServices.saveImage(images);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @GetMapping(path = "/find")
    public ResponseEntity<?> find() {
        List<Images> images = imagesServices.findAll();
        return ResponseEntity.ok(images);
    }

    @GetMapping(path = "/task/{taskId}")
    public ResponseEntity<?> findByTask(@PathVariable Long taskId, Authentication authentication) {
        Tasks task = taskServices.findById(taskId);
        if (task != null && !taskServices.canAccessTask(task, authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "You can only view attachments on tasks assigned to you"));
        }
        return ResponseEntity.ok(imagesServices.findByTaskId(taskId));
    }
}

