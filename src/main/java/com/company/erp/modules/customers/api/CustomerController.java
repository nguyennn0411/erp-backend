package com.company.erp.modules.customers.api;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.customers.application.CustomerService;
import com.company.erp.modules.customers.application.CustomerService.CustomerView;
import com.company.erp.modules.customers.domain.Customer;
import com.company.erp.shared.export.Csv;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/customers")
@Tag(name = "Customers")
class CustomerController {

    private static final Map<String, String> SORTS = Map.of("fullName", "fullName", "email", "email", "createdAt", "createdAt",
            "updatedAt", "updatedAt");

    record CustomerRequest(@NotBlank @Size(max = 300) String fullName, @Email @Size(max = 320) String email,
            @Size(max = 50) String phone, @Size(max = 5000) String notes, Customer.Status status, Long version) {
    }

    private final CustomerService service;

    CustomerController(CustomerService service) {
        this.service = service;
    }

    @GetMapping
    PageResponse<CustomerView> list(@RequestParam(required = false) String q, @RequestParam(required = false) Customer.Status status,
            @RequestParam(required = false) Customer.Source source, @RequestParam(required = false) UUID storeId,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return service.list(q, status, source, storeId, PageQuery.of(page, size, sort, SORTS, Sort.by("fullName")));
    }

    @GetMapping("/export")
    ResponseEntity<byte[]> export(@RequestParam(required = false) String q, @RequestParam(required = false) UUID storeId) {
        return Csv.download(service.exportCsv(q, storeId), "customers-" + LocalDate.now() + ".csv");
    }

    @GetMapping("/{id}")
    CustomerView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CustomerView create(@Valid @RequestBody CustomerRequest r) {
        return service.create(r.fullName(), r.email(), r.phone(), r.notes());
    }

    @PutMapping("/{id}")
    CustomerView update(@PathVariable UUID id, @Valid @RequestBody CustomerRequest r) {
        return service.update(id, r.fullName(), r.email(), r.phone(), r.notes(), r.status(), r.version());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
