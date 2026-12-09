package com.prakalpa.api.controllers;

import com.prakalpa.api.models.Comments;
import com.prakalpa.api.services.CommentsServices;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/users/comments")
public class CommentsController {

    @Autowired
    private CommentsServices commentsServices;

    @PostMapping(path = "/create")
    public ResponseEntity<?> create(@RequestBody Comments comments) {
        if (comments.getStatements() == null || comments.getStatements().isBlank()) {
            return ResponseEntity.badRequest().body("Comment statement is required");
        }
        commentsServices.create(comments);
        return ResponseEntity.ok("Comment added successfully!");
    }

    @GetMapping(path = "/find")
    public ResponseEntity<List<Comments>> find() {
        return ResponseEntity.ok(commentsServices.findAll());
    }

    @GetMapping(path = "/task/{taskId}")
    public ResponseEntity<List<Comments>> findByTask(@PathVariable Long taskId) {
        return ResponseEntity.ok(commentsServices.findByTaskId(taskId));
    }
}
