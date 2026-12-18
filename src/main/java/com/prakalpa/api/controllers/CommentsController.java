package com.prakalpa.api.controllers;

import com.prakalpa.api.models.Comments;
import com.prakalpa.api.models.Tasks;
import com.prakalpa.api.services.CommentsServices;
import com.prakalpa.api.services.TaskServices;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/users/comments")
public class CommentsController {

    @Autowired
    private CommentsServices commentsServices;

    @Autowired
    private TaskServices taskServices;

    @PostMapping(path = "/create")
    public ResponseEntity<?> create(@RequestBody Comments comments, Authentication authentication) {
        if (comments.getStatements() == null || comments.getStatements().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Comment statement is required"));
        }
        if (comments.getTasks() != null && comments.getTasks().getId() != null) {
            Tasks task = taskServices.findById(comments.getTasks().getId());
            if (task == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Task not found"));
            }
            if (!taskServices.canAccessTask(task, authentication)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("message", "You can only comment on tasks assigned to you"));
            }
        }
        commentsServices.create(comments);
        return ResponseEntity.status(HttpStatus.CREATED).body(comments);
    }

    @GetMapping(path = "/find")
    public ResponseEntity<List<Comments>> find() {
        return ResponseEntity.ok(commentsServices.findAll());
    }

    @GetMapping(path = "/task/{taskId}")
    public ResponseEntity<?> findByTask(@PathVariable Long taskId, Authentication authentication) {
        Tasks task = taskServices.findById(taskId);
        if (task != null && !taskServices.canAccessTask(task, authentication)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "You can only view comments on tasks assigned to you"));
        }
        return ResponseEntity.ok(commentsServices.findByTaskId(taskId));
    }
}
