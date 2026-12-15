package com.company.erp.modules.workflow.domain;

/** F26 statuses; CANCELLED replaces moving the row to the archive tab. */
public enum TaskStatus {
    TODO, IN_PROGRESS, QC_PENDING, REVISION, APPROVED, DONE, BLOCKED, CANCELLED;

    /** Still being worked on (not yet approved). */
    public boolean active() {
        return this == TODO || this == IN_PROGRESS || this == QC_PENDING || this == REVISION || this == BLOCKED;
    }

    /** A dependent task may start. */
    public boolean ready() {
        return this == APPROVED || this == DONE;
    }
}
