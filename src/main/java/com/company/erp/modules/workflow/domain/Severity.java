package com.company.erp.modules.workflow.domain;

/** SYS-04 severities. */
public enum Severity {
    CRITICAL, MAJOR, MINOR;

    /** Nothing may be approved, accepted or launched while such an issue is open. */
    public boolean blocking() {
        return this != MINOR;
    }
}
