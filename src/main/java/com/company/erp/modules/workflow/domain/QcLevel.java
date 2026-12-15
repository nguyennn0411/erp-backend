package com.company.erp.modules.workflow.domain;

/** Who checks: the performer, the assigned reviewer, the approver, or the person receiving the output. */
public enum QcLevel {
    SELF_QC, LEADER_QC, APPROVAL, RECEIVER_ACCEPTANCE
}
