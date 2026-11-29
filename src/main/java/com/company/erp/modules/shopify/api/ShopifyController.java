package com.company.erp.modules.shopify.api;

import java.net.URI;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.company.erp.modules.shopify.application.OAuthService;
import com.company.erp.modules.shopify.application.ShopifyStoreService;
import com.company.erp.modules.shopify.application.ShopifyStoreService.ConnectionView;
import com.company.erp.modules.shopify.application.ShopifyStoreService.Dashboard;
import com.company.erp.modules.shopify.application.ShopifyStoreService.EventView;
import com.company.erp.modules.shopify.application.ShopifyStoreService.JobView;
import com.company.erp.modules.shopify.application.WebhookProcessor;
import com.company.erp.modules.shopify.domain.SyncJob;
import com.company.erp.shared.pagination.PageQuery;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Shopify")
class ShopifyController {

    record StartRequest(@NotBlank @Size(max = 255) String shopDomain, UUID storeId, @Size(max = 200) String storeName) {
    }

    record SyncRequest(Boolean full) {
    }

    private final OAuthService oauth;
    private final ShopifyStoreService stores;
    private final WebhookProcessor webhooks;

    ShopifyController(OAuthService oauth, ShopifyStoreService stores, WebhookProcessor webhooks) {
        this.oauth = oauth;
        this.stores = stores;
        this.webhooks = webhooks;
    }

    @GetMapping("/shopify/status")
    ShopifyStoreService.Status status() {
        return stores.status();
    }

    @PostMapping("/shopify/oauth/start")
    OAuthService.StartResult start(@Valid @RequestBody StartRequest r) {
        return oauth.start(r.shopDomain(), r.storeId(), r.storeName());
    }

    /** Browser redirect target registered as the app's redirect URI (reached through the web app's /api proxy). */
    @GetMapping("/shopify/oauth/callback")
    @Operation(summary = "OAuth redirect URI (browser navigation)")
    ResponseEntity<Void> callback(@RequestParam Map<String, String> params) {
        String location;
        if (CurrentUser.find().isEmpty()) {
            location = "/login";
        } else {
            OAuthService.CallbackResult r = oauth.callback(params);
            location = r.errorCode() != null
                    ? (r.storeId() != null ? "/shopify/stores/" + r.storeId() : "/shopify/stores") + "?error=" + r.errorCode()
                    : "/shopify/stores/" + r.storeId() + "?connected=1";
        }
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(location)).build();
    }

    /** Webhook endpoint: HMAC over the raw body; 401 on invalid signature, 200 otherwise (duplicates included). */
    @PostMapping("/shopify/webhooks")
    ResponseEntity<Void> webhook(@RequestBody(required = false) byte[] body,
            @RequestHeader(value = "X-Shopify-Topic", required = false) String topic,
            @RequestHeader(value = "X-Shopify-Shop-Domain", required = false) String shop,
            @RequestHeader(value = "X-Shopify-Hmac-Sha256", required = false) String hmac,
            @RequestHeader(value = "X-Shopify-Webhook-Id", required = false) String webhookId,
            @RequestHeader(value = "X-Shopify-Event-Id", required = false) String eventId,
            @RequestHeader(value = "X-Shopify-API-Version", required = false) String apiVersion,
            @RequestHeader(value = "X-Shopify-Triggered-At", required = false) String triggeredAt) {
        var outcome = webhooks.receive(new WebhookProcessor.Delivery(topic, shop, hmac, webhookId, eventId, apiVersion, triggeredAt,
                body == null ? new byte[0] : body));
        return ResponseEntity.status(outcome == WebhookProcessor.Outcome.INVALID_SIGNATURE ? HttpStatus.UNAUTHORIZED : HttpStatus.OK)
                .build();
    }

    @GetMapping("/stores/{storeId}/connection")
    ConnectionView connection(@PathVariable UUID storeId) {
        return stores.connection(storeId);
    }

    @PostMapping("/stores/{storeId}/sync")
    @ResponseStatus(HttpStatus.ACCEPTED)
    JobView sync(@PathVariable UUID storeId, @RequestBody(required = false) SyncRequest r) {
        return stores.requestSync(storeId, r != null && Boolean.TRUE.equals(r.full()));
    }

    @PostMapping("/stores/{storeId}/disconnect")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disconnect(@PathVariable UUID storeId) {
        stores.disconnect(storeId);
    }

    @GetMapping("/stores/{storeId}/sync-jobs")
    PageResponse<JobView> jobs(@PathVariable UUID storeId, @RequestParam(required = false) SyncJob.Status status,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return stores.jobs(storeId, status, PageQuery.of(page, size, null, Map.of(), Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @PostMapping("/sync-jobs/{jobId}/retry")
    JobView retry(@PathVariable UUID jobId) {
        return stores.retry(jobId);
    }

    @GetMapping("/stores/{storeId}/webhook-events")
    PageResponse<EventView> events(@PathVariable UUID storeId, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return stores.webhookEvents(storeId, PageQuery.of(page, size, null, Map.of(), Sort.unsorted()));
    }

    @GetMapping("/sync/dashboard")
    Dashboard dashboard() {
        return stores.dashboard();
    }
}
