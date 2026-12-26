package com.company.erp.modules.workflow.domain;

/** F28 statuses. */
public enum IssueStatus {
    OPEN, IN_REPAIR, READY_FOR_RECHECK, ESCALATED, CLOSED, WONT_FIX;

    public boolean open() {
        return this != CLOSED && this != WONT_FIX;
    }
}
