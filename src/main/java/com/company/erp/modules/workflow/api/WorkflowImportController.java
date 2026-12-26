package com.company.erp.modules.workflow.api;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.company.erp.modules.workflow.application.ImportService;
import com.company.erp.modules.workflow.application.ImportService.Report;
import com.company.erp.shared.exceptions.ErpException;

import io.swagger.v3.oas.annotations.tags.Tag;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The file is sent with both calls and never stored. {@code people}: JSON object, name in the file → user id or null. */
@RestController
@RequestMapping(path = "/api/v1/workflow/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
@Tag(name = "Operations workflow")
class WorkflowImportController {

    private final ImportService imports;
    private final JsonMapper json;

    WorkflowImportController(ImportService imports, JsonMapper json) {
        this.imports = imports;
        this.json = json;
    }

    @PostMapping("/preview")
    Report preview(@RequestParam MultipartFile file, @RequestParam(required = false) String people) throws IOException {
        return imports.preview(file.getBytes(), people(people));
    }

    @PostMapping
    Report commit(@RequestParam MultipartFile file, @RequestParam(required = false) String people, @RequestParam String fingerprint) throws IOException {
        return imports.commit(file.getBytes(), people(people), fingerprint);
    }

    private Map<String, UUID> people(String value) {
        if (value == null || value.isBlank()) return Map.of();
        try {
            Map<String, UUID> m = json.readValue(value, new TypeReference<HashMap<String, UUID>>() { });
            return m == null ? Map.of() : m;
        } catch (JacksonException e) {
            throw ErpException.badRequest("BAD_REQUEST", "Malformed people mapping");
        }
    }
}
