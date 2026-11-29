package com.company.erp.modules.audit.api;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.audit.application.AuditService;
import com.company.erp.modules.audit.application.AuditService.AuditView;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/audit-logs")
@Tag(name = "Audit logs")
class AuditController {

    private static final Map<String, String> SORTS = Map.of("createdAt", "createdAt", "action", "action");

    private final AuditService service;

    AuditController(AuditService service) {
        this.service = service;
    }

    @GetMapping
    PageResponse<AuditView> list(@RequestParam(required = false) String action,
            @RequestParam(required = false) String resourceType, @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return service.search(new AuditService.Filter(action, resourceType, actorId, from, to),
                PageQuery.of(page, size, sort, SORTS, Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @GetMapping("/export")
    void export(@RequestParam(required = false) String action, @RequestParam(required = false) String resourceType,
            @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            HttpServletResponse response) throws IOException {
        var filter = new AuditService.Filter(action, resourceType, actorId, from, to);
        var buffer = new java.io.StringWriter();
        service.exportCsv(filter, buffer); // authorization checked before any byte is written
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"audit-logs-" + LocalDate.now() + ".csv\"");
        var writer = new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8);
        writer.write('﻿'); // BOM so Excel opens UTF-8 Vietnamese text correctly
        writer.write(buffer.toString());
        writer.flush();
    }
}
