package com.company.erp.modules.company.application;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.company.domain.Branch;
import com.company.erp.modules.company.domain.Company;
import com.company.erp.modules.company.repository.BranchRepository;
import com.company.erp.modules.company.repository.CompanyRepository;

@Service
class CompanyDirectoryService implements CompanyDirectory {

    private final CompanyRepository companies;
    private final BranchRepository branches;

    CompanyDirectoryService(CompanyRepository companies, BranchRepository branches) {
        this.companies = companies;
        this.branches = branches;
    }

    static CompanySummary toSummary(Company c) {
        return new CompanySummary(c.getId(), c.getCode(), c.getName(), c.getStatus().name(), c.isRequireMfa(),
                c.getBaseCurrency(), c.getTimezone(), c.getDefaultLocale());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CompanySummary> findById(UUID companyId) {
        return companies.findById(companyId).map(CompanyDirectoryService::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CompanySummary> findAllByIds(Collection<UUID> ids) {
        return companies.findAllById(ids).stream().map(CompanyDirectoryService::toSummary).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<CompanySummary> findAllActive() {
        return companies.findByStatusOrderByName(Company.Status.ACTIVE).stream().map(CompanyDirectoryService::toSummary)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean branchExists(UUID companyId, UUID branchId) {
        return branches.existsByIdAndCompanyId(branchId, companyId);
    }

    @Override
    @Transactional(readOnly = true)
    public BranchStats branchStats(UUID companyId) {
        return new BranchStats(branches.countByCompanyId(companyId),
                branches.countByCompanyIdAndStatus(companyId, Branch.Status.ACTIVE));
    }
}
