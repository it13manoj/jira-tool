package com.prakalpa.api.repository;

import com.prakalpa.api.models.Comments;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CommentsRepository extends JpaRepository<Comments, Long> {
    List<Comments> findByTasks_Id(Long taskId);

    Optional<Comments> findByJiraCommentId(String jiraCommentId);
}
