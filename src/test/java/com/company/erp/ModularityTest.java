package com.company.erp;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/** Verifies module boundaries: no cycles, no access to other modules' internal packages. */
class ModularityTest {

    private final ApplicationModules modules = ApplicationModules.of(CompanyErpApplication.class);

    @Test
    void detectsExpectedModules() {
        assertThat(modules.stream().map(ApplicationModule::getIdentifier).map(Object::toString))
                .contains("shared", "modules.identity", "modules.company", "modules.access", "modules.audit",
                        "modules.analytics", "modules.organization", "modules.employees", "modules.attendance", "modules.leave",
                        "modules.payroll", "modules.kpi", "modules.projects", "modules.tasks", "modules.stores", "modules.shopify",
                        "modules.products", "modules.customers", "modules.sales", "modules.inventory", "modules.procurement", "modules.workflow", "modules.notifications");
    }

    @Test
    void verifiesModuleStructure() {
        modules.verify();
    }

    @Test
    void writesModuleDocumentation() {
        new Documenter(modules, Documenter.Options.defaults().withOutputFolder("target/modulith-docs"))
                .writeModulesAsPlantUml()
                .writeIndividualModulesAsPlantUml();
    }
}
