package com.prakalpa.api.models;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.persistence.*;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.sql.Date;
import java.time.LocalDateTime;

@Data
@Getter
@Setter
@Entity
@Table(name = "tasks")
public class Tasks {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @JsonAlias("Id")
    private Long Id;

    @Column(name = "summary")
    @JsonAlias("Summary")
    private String Summary;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "jira_issue_id", length = 100)
    private String jiraIssueId;

    @Column(name = "jira_issue_key", length = 50)
    private String jiraIssueKey;

    @Column(name = "due_date")
    private Date dueDate;

    @Column(name = "environment")
    private String environment;

    @Column(name = "components")
    private String components;


    @Column(name = "story_point")
    private long storyPoint;


    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "project_id")
    private Projects projects;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "assign_to", nullable = false)
    private Users assignTo;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "stages", nullable = false)
    private Stages stages;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "priority", nullable = false)
    private Priority priority;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "permissions", nullable = false)
    private Permissions permissions;

    @Column(name = "status")
    private boolean status;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "created_by", nullable = false)
    private Users createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
