package com.company.erp.modules.employees.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.employees.domain.Employee;

public interface EmployeeRepository extends JpaRepository<Employee, UUID> {

    Optional<Employee> findByIdAndCompanyId(UUID id, UUID companyId);

    Optional<Employee> findByCompanyIdAndUserId(UUID companyId, UUID userId);

    List<Employee> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    List<Employee> findByCompanyIdOrderByCodeAsc(UUID companyId);

    List<Employee> findByCompanyIdAndDepartmentIdInOrderByCodeAsc(UUID companyId, Collection<UUID> departmentIds);

    @Query("select count(e) > 0 from Employee e where e.companyId = :companyId and lower(e.code) = lower(:code) and e.id <> :excludeId")
    boolean codeTaken(@Param("companyId") UUID companyId, @Param("code") String code, @Param("excludeId") UUID excludeId);

    @Query("select count(e) > 0 from Employee e where e.companyId = :companyId and e.userId = :userId and e.id <> :excludeId")
    boolean userLinked(@Param("companyId") UUID companyId, @Param("userId") UUID userId, @Param("excludeId") UUID excludeId);

    @Query("""
            select e from Employee e where e.companyId = :companyId
              and (:restrict = false or e.departmentId in :departmentIds)
              and (:departmentId is null or e.departmentId = :departmentId)
              and (:status is null or e.status = :status)
              and (:type is null or e.employmentType = :type)
              and (:q is null or lower(e.fullName) like lower(concat('%', cast(:q as string), '%'))
                   or lower(e.code) like lower(concat('%', cast(:q as string), '%'))
                   or lower(coalesce(e.workEmail, '')) like lower(concat('%', cast(:q as string), '%')))
            """)
    Page<Employee> search(@Param("companyId") UUID companyId, @Param("q") String q, @Param("departmentId") UUID departmentId,
            @Param("status") Employee.Status status, @Param("type") Employee.EmploymentType type,
            @Param("restrict") boolean restrict, @Param("departmentIds") Collection<UUID> departmentIds, Pageable pageable);

    /** Employees employed at some point during [from, to]. */
    @Query("""
            select e from Employee e where e.companyId = :companyId and e.hireDate <= :to
              and (e.terminationDate is null or e.terminationDate >= :from)
            order by e.code
            """)
    List<Employee> employedBetween(@Param("companyId") UUID companyId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    interface DepartmentCount {
        UUID getDepartmentId();

        long getCount();
    }

    @Query(value = """
            select department_id as departmentId, count(*) as count from employees
            where company_id = :companyId and status <> 'TERMINATED' group by department_id
            """, nativeQuery = true)
    List<DepartmentCount> headcountByDepartment(@Param("companyId") UUID companyId);

    long countByCompanyIdAndStatusNot(UUID companyId, Employee.Status status);

    long countByCompanyIdAndStatus(UUID companyId, Employee.Status status);
}
