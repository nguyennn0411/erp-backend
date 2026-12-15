package com.company.erp.modules.workflow.domain;

/** Why a task waits: the product's C2, another task, or something outside the team (e.g. a supplier). */
public enum BlockedKind {
    C2, TASK, EXTERNAL
}
