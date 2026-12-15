package com.company.erp.modules.workflow.domain;

/** Derived from the error counts, never chosen by hand (F27 "Expected Result"). */
public enum QcResult {
    PASS, PASS_WITH_MINOR, FAIL;

    public static QcResult of(int critical, int major, int minor) {
        return critical + major > 0 ? FAIL : minor > 0 ? PASS_WITH_MINOR : PASS;
    }
}
