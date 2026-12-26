package com.company.erp.modules.workflow.domain;

/** SUPERSEDED: the output was sent back for repair after this receipt or while it was waiting; it has to be handed over again. */
public enum HandoffStatus {
    SENT, ACCEPTED, RETURNED, SUPERSEDED, WITHDRAWN
}
