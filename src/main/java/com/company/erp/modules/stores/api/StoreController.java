package com.company.erp.modules.stores.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.stores.application.StoreService;
import com.company.erp.modules.stores.application.StoreService.StoreView;
import com.company.erp.modules.stores.domain.Store;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/stores")
@Tag(name = "Stores")
class StoreController {

    record StoreRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,50}") String code, @NotBlank @Size(max = 200) String name,
            Store.Status status, Boolean syncEnabled, @Min(5) @Max(1440) Integer syncIntervalMinutes, @Min(0) @Max(60) Integer handlingDays,
            Long version) {
        StoreService.StoreCommand toCommand() {
            return new StoreService.StoreCommand(code, name, status, syncEnabled == null || syncEnabled,
                    syncIntervalMinutes == null ? 15 : syncIntervalMinutes, handlingDays == null ? 3 : handlingDays, version);
        }
    }

    private final StoreService service;

    StoreController(StoreService service) {
        this.service = service;
    }

    @GetMapping
    List<StoreView> list() {
        return service.listVisible();
    }

    @GetMapping("/{id}")
    StoreView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    StoreView create(@Valid @RequestBody StoreRequest r) {
        return service.create(r.toCommand());
    }

    @PutMapping("/{id}")
    StoreView update(@PathVariable UUID id, @Valid @RequestBody StoreRequest r) {
        return service.update(id, r.toCommand());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
