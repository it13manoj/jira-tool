package com.prakalpa.api.models;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Getter
@Setter
@Entity
@Table(name="projects")
public class Projects {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @JsonAlias("Id")
    private Long Id;

    @Column(name = "project_name")
    private String projectName;

    @Column(name = "project_key")
    private String projectKey;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "project_type", nullable = false)
    private ProjectTypes projectTypes;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "project_template", nullable = false)
    private Template template;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "project_leads", nullable = false)
    private Users leads;

    @Column(name = "assignee")
    private String assignee;

    @Column(name = "access_level")
    private boolean accessLevel;

    @Column(name = "status")
    private Long status;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "project_categories", nullable = false)
    private Categories categories;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "project_stage", nullable = false)
    private Stages stages;


    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "created_by", nullable = false)
    private Users createdBy;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "jira_project_id", length = 100)
    private String jiraProjectId;

    @Column(name = "jira_site_url", length = 500)
    private String jiraSiteUrl;

    @Column(name = "avatar_url", length = 500)
    private String avatarUrl;

    @Column(name = "synced_from_jira")
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private Boolean syncedFromJira = false;

    public boolean isSyncedFromJira() {
        return Boolean.TRUE.equals(syncedFromJira);
    }

    public void setSyncedFromJira(Boolean syncedFromJira) {
        this.syncedFromJira = Boolean.TRUE.equals(syncedFromJira);
    }

    @Column(name = "last_synced_at")
    private LocalDateTime lastSyncedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;


}
