package com.company.erp.modules.audit.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AuditCsvTest {

    @Test
    void quotesAndNeutralisesFormulaInjection() {
        assertThat(AuditService.csv(null)).isEmpty();
        assertThat(AuditService.csv("plain")).isEqualTo("plain");
        assertThat(AuditService.csv("a,b")).isEqualTo("\"a,b\"");
        assertThat(AuditService.csv("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
        assertThat(AuditService.csv("x,\"y\"")).isEqualTo("\"x,\"\"y\"\"\"");
        assertThat(AuditService.csv("=HYPERLINK(1)")).isEqualTo("'=HYPERLINK(1)");
        assertThat(AuditService.csv("@SUM(A1)")).isEqualTo("'@SUM(A1)");
    }
}
