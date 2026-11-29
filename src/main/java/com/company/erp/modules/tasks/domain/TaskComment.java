package com.company.erp.modules.tasks.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "task_comments")
public class TaskComment extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "author_id", updatable = false)
    private UUID authorId;

    @Column(nullable = false, length = 5000)
    private String body;

    @Column(nullable = false)
    private boolean edited;

    protected TaskComment() {
    }

    public TaskComment(UUID companyId, UUID taskId, UUID authorId, String body) {
        this.companyId = companyId;
        this.taskId = taskId;
        this.authorId = authorId;
        this.body = body.trim();
    }

    public void edit(String body) {
        this.body = body.trim();
        this.edited = true;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getTaskId() { return taskId; }
    public UUID getAuthorId() { return authorId; }
    public String getBody() { return body; }
    public boolean isEdited() { return edited; }
}
