package com.company.erp.modules.tasks.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.company.erp.shared.persistence.BaseEntity;

@Entity
@Table(name = "task_checklist_items")
public class ChecklistItem extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(nullable = false, length = 500)
    private String content;

    @Column(nullable = false)
    private boolean done;

    @Column(nullable = false)
    private int position;

    protected ChecklistItem() {
    }

    public ChecklistItem(UUID companyId, UUID taskId, String content, int position) {
        this.companyId = companyId;
        this.taskId = taskId;
        this.content = content.trim();
        this.position = position;
    }

    public void update(String content, Boolean done) {
        if (content != null && !content.isBlank()) this.content = content.trim();
        if (done != null) this.done = done;
    }

    public UUID getCompanyId() { return companyId; }
    public UUID getTaskId() { return taskId; }
    public String getContent() { return content; }
    public boolean isDone() { return done; }
    public int getPosition() { return position; }
}
