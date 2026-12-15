package com.company.erp.modules.workflow.domain;

/** Departments of the workflow; CNT / IMV / WEB / ADS depend on the product's C2 hand-off. */
public enum Department {
    RND, CNT, IMV, WEB, ADS, FUL, SYS;

    public boolean needsC2() {
        return this == CNT || this == IMV || this == WEB || this == ADS;
    }
}
