package com.company.erp.modules.access.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.access.domain.Permission;

public interface PermissionRepository extends JpaRepository<Permission, String> {

    List<Permission> findAllByOrderByModuleAscResourceAscActionAsc();
}
