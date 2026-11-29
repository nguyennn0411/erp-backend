package com.company.erp.modules.company.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.company.application.CompanyService;
import com.company.erp.modules.company.application.CompanyService.CompanyView;
import com.company.erp.modules.company.domain.Company;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/companies")
@Tag(name = "Companies")
class CompanyController {

    record CreateCompanyRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{2,50}") String code,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 255) String legalName,
            @Size(max = 50) String taxCode,
            @Pattern(regexp = "[A-Za-z]{3}") String baseCurrency,
            @Size(max = 64) String timezone,
            @Pattern(regexp = "vi|en") String defaultLocale) {
    }

    record UpdateCompanyRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 255) String legalName,
            @Size(max = 50) String taxCode,
            @Email @Size(max = 320) String email,
            @Size(max = 50) String phone,
            @Size(max = 255) String website,
            @Size(max = 500) String address,
            @NotBlank @Pattern(regexp = "[A-Za-z]{3}") String baseCurrency,
            @NotBlank @Size(max = 64) String timezone,
            @NotBlank @Pattern(regexp = "vi|en") String defaultLocale,
            @NotNull @Min(1) @Max(12) Short fiscalYearStartMonth,
            @NotNull Boolean requireMfa,
            @NotNull Long version) {
    }

    private final CompanyService service;

    CompanyController(CompanyService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a company; the caller becomes Company Owner")
    CompanyView create(@Valid @RequestBody CreateCompanyRequest r) {
        return service.create(new CompanyService.CreateCompanyCommand(r.code(), r.name(), r.legalName(), r.taxCode(),
                r.baseCurrency(), r.timezone(), r.defaultLocale()));
    }

    @GetMapping("/current")
    @Operation(summary = "Profile and settings of the active company (X-Company-Id)")
    CompanyView current() {
        return service.current();
    }

    @PutMapping("/current")
    @Operation(summary = "Update profile/settings; requires the current version for optimistic locking")
    CompanyView update(@Valid @RequestBody UpdateCompanyRequest r) {
        return service.updateCurrent(new Company.Profile(r.name(), r.legalName(), r.taxCode(), r.email(), r.phone(),
                r.website(), r.address(), r.baseCurrency(), r.timezone(), r.defaultLocale(), r.fiscalYearStartMonth(),
                r.requireMfa()), r.version());
    }
}
