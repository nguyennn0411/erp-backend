package com.company.erp.modules.workflow.domain;

/** Only an approved metric may be used to judge anybody's work. */
public enum MetricStatus {
    PROPOSED, MEASURING, APPROVED, RETIRED
}
