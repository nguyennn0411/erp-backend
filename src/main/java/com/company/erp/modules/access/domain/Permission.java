package com.company.erp.modules.access.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Global permission catalog entry ({@code resource:action}), seeded and evolved by Flyway migrations. */
@Entity
@Table(name = "permissions")
public class Permission {

    @Id
    @Column(length = 100)
    private String code;

    @Column(nullable = false, length = 50)
    private String module;

    @Column(nullable = false, length = 50)
    private String resource;

    @Column(nullable = false, length = 20)
    private String action;

    @Column(length = 255)
    private String description;

    protected Permission() {
    }

    public String getCode() { return code; }
    public String getModule() { return module; }
    public String getResource() { return resource; }
    public String getAction() { return action; }
    public String getDescription() { return description; }
}
