package com.company.erp.shared.auditing;

import java.util.Map;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import com.company.erp.shared.security.AuthenticatedUser;
import com.company.erp.shared.security.CurrentUser;
import com.company.erp.shared.tenant.TenantContext;

/** Convenience publisher that fills actor and company from the current request context. */
@Component
public class AuditPublisher {

    private final ApplicationEventPublisher events;

    public AuditPublisher(ApplicationEventPublisher events) {
        this.events = events;
    }

    /** Records an action in the current tenant (company from the verified request context). */
    public void record(String action, String resourceType, Object resourceId, String summary, Map<String, Object> details) {
        recordFor(TenantContext.companyId().orElse(null), action, resourceType, resourceId, summary, details);
    }

    public void recordFor(UUID companyId, String action, String resourceType, Object resourceId, String summary,
            Map<String, Object> details) {
        AuthenticatedUser actor = CurrentUser.find().orElse(null);
        events.publishEvent(new AuditEvent(companyId, actor == null ? null : actor.id(), actor == null ? null : actor.email(),
                action, resourceType, resourceId == null ? null : resourceId.toString(), summary,
                details == null ? Map.of() : details));
    }

    /** For unauthenticated flows (login) where the actor is known explicitly. */
    public void recordAs(UUID actorId, String actorEmail, String action, String summary, Map<String, Object> details) {
        events.publishEvent(new AuditEvent(null, actorId, actorEmail, action, "user", actorId == null ? null : actorId.toString(),
                summary, details == null ? Map.of() : details));
    }
}
