package com.company.erp.modules.audit.application;

import java.io.IOException;
import java.io.Writer;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.company.erp.modules.audit.AuditQueries;
import com.company.erp.modules.audit.domain.AuditLog;
import com.company.erp.modules.audit.repository.AuditLogRepository;
import com.company.erp.shared.auditing.AuditEvent;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;

import tools.jackson.databind.json.JsonMapper;

@Service
public class AuditService implements AuditQueries {

    public record AuditView(UUID id, String action, String resourceType, String resourceId, String summary,
            UUID actorUserId, String actorEmail, String ipAddress, String details, Instant createdAt) {
        static AuditView of(AuditLog a) {
            return new AuditView(a.getId(), a.getAction(), a.getResourceType(), a.getResourceId(), a.getSummary(),
                    a.getActorUserId(), a.getActorEmail(), a.getIpAddress(), a.getDetails(), a.getCreatedAt());
        }
    }

    public record Filter(String action, String resourceType, UUID actorId, Instant from, Instant to) {
    }

    private static final int MAX_EXPORT_ROWS = 50_000;

    private final AuditLogRepository repository;
    private final AccessControl access;
    private final JsonMapper json = JsonMapper.builder().build();

    public AuditService(AuditLogRepository repository, AccessControl access) {
        this.repository = repository;
        this.access = access;
    }

    /** Persists audit events synchronously, inside the business transaction that produced them. */
    @EventListener
    @Transactional
    public void on(AuditEvent e) {
        String ip = null;
        String ua = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest req = attrs.getRequest();
            ip = req.getRemoteAddr();
            ua = req.getHeader("User-Agent");
        }
        String details = e.details() == null || e.details().isEmpty() ? null : json.writeValueAsString(e.details());
        repository.save(new AuditLog(e.companyId(), e.actorUserId(), e.actorEmail(), e.action(), e.resourceType(),
                e.resourceId(), e.summary(), details, ip, ua));
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditView> search(Filter f, Pageable pageable) {
        access.require("audit:read");
        return PageResponse.of(query(f, pageable), AuditView::of);
    }

    @Transactional(readOnly = true)
    public int exportCsv(Filter f, Writer out) throws IOException {
        access.require("audit:export");
        out.write("created_at,action,resource_type,resource_id,actor_email,ip_address,summary\n");
        int written = 0;
        int page = 0;
        Page<AuditLog> p;
        do {
            p = query(f, PageRequest.of(page++, 1000, Sort.by(Sort.Direction.DESC, "createdAt")));
            for (AuditLog a : p.getContent()) {
                out.write(String.join(",", csv(a.getCreatedAt().toString()), csv(a.getAction()), csv(a.getResourceType()),
                        csv(a.getResourceId()), csv(a.getActorEmail()), csv(a.getIpAddress()), csv(a.getSummary())));
                out.write("\n");
                written++;
            }
        } while (p.hasNext() && written < MAX_EXPORT_ROWS);
        return written;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditEntry> recent(UUID companyId) {
        return repository.findTop10ByCompanyIdOrderByCreatedAtDesc(companyId).stream()
                .map(a -> new AuditEntry(a.getId(), a.getAction(), a.getResourceType(), a.getResourceId(), a.getSummary(),
                        a.getActorUserId(), a.getActorEmail(), a.getCreatedAt()))
                .toList();
    }

    private Page<AuditLog> query(Filter f, Pageable pageable) {
        return repository.search(access.requireCompanyId(), blank(f.action()), blank(f.resourceType()), f.actorId(),
                f.from(), f.to(), pageable);
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** RFC 4180 quoting plus formula-injection neutralisation for spreadsheet consumers. */
    static String csv(String v) {
        if (v == null) return "";
        String s = v;
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) {
            s = "'" + s;
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    static Map<String, String> sorts() {
        return Map.of("createdAt", "createdAt", "action", "action");
    }
}
