package com.prakalpa.api.repository;

import com.prakalpa.api.models.Projects;
import com.prakalpa.api.models.Users;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ProjectRepository extends JpaRepository<Projects, Long> {
    Optional<Projects> findById(Long id);

    List<Projects> findByLeads(Users leads);

    List<Projects> findByCreatedBy(Users createdBy);

    Optional<Projects> findByJiraProjectId(String jiraProjectId);

    Optional<Projects> findByProjectKey(String projectKey);
}
