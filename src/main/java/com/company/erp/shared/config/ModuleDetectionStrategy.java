package com.company.erp.shared.config;

import java.util.stream.Stream;

import org.springframework.modulith.core.ApplicationModuleDetectionStrategy;
import org.springframework.modulith.core.JavaPackage;

/**
 * Detects application modules in the layout {@code com.company.erp.shared} and
 * {@code com.company.erp.modules.<module>}. Registered via {@code spring.modulith.detection-strategy}.
 */
public class ModuleDetectionStrategy implements ApplicationModuleDetectionStrategy {

    @Override
    public Stream<JavaPackage> getModuleBasePackages(JavaPackage basePackage) {
        return basePackage.getDirectSubPackages().stream().flatMap(pkg -> {
            if (pkg.getLocalName().equals("modules")) {
                return pkg.getDirectSubPackages().stream();
            }
            return Stream.of(pkg);
        });
    }
}
