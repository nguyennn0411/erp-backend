package com.company.erp.modules.customers.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.customers.CustomerImport;
import com.company.erp.modules.customers.domain.Customer;
import com.company.erp.modules.customers.domain.CustomerStoreLink;
import com.company.erp.modules.customers.repository.CustomerRepository;
import com.company.erp.modules.customers.repository.CustomerStoreLinkRepository;
import com.company.erp.modules.stores.StoreDirectory;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.export.Csv;
import com.company.erp.shared.pagination.PageResponse;
import com.company.erp.shared.security.AccessControl;

/** CRM customers: internal records plus customers synced from stores, deduplicated by email. */
@Service
public class CustomerService implements CustomerImport {

    public record StoreLinkView(UUID storeId, String storeName, String externalId, long ordersCount, BigDecimal amountSpent,
            String currency, boolean redacted) {
    }

    public record CustomerView(UUID id, String fullName, String email, String phone, String source, String status, String notes,
            List<StoreLinkView> stores, long totalOrders, long version, Instant createdAt, Instant updatedAt) {
    }

    private final CustomerRepository customers;
    private final CustomerStoreLinkRepository links;
    private final StoreDirectory stores;
    private final AccessControl access;
    private final AuditPublisher audit;

    public CustomerService(CustomerRepository customers, CustomerStoreLinkRepository links, StoreDirectory stores,
            AccessControl access, AuditPublisher audit) {
        this.customers = customers;
        this.links = links;
        this.stores = stores;
        this.access = access;
        this.audit = audit;
    }

    // ---------------------------------------------------------------- UI API

    @Transactional(readOnly = true)
    public PageResponse<CustomerView> list(String q, Customer.Status status, Customer.Source source, UUID storeId, Pageable pageable) {
        access.require("customer:read");
        UUID companyId = access.requireCompanyId();
        var page = customers.search(companyId, q == null || q.isBlank() ? null : q.trim(), status, source, storeId, pageable);
        Map<UUID, List<CustomerStoreLink>> byCustomer = links.findByCustomerIdIn(page.getContent().stream().map(Customer::getId).toList())
                .stream().collect(Collectors.groupingBy(CustomerStoreLink::getCustomerId));
        Map<UUID, StoreDirectory.StoreInfo> storeIdx = storeIndex(companyId, byCustomer.values().stream().flatMap(List::stream).toList());
        return PageResponse.of(page, c -> view(c, byCustomer.getOrDefault(c.getId(), List.of()), storeIdx));
    }

    @Transactional(readOnly = true)
    public CustomerView get(UUID id) {
        access.require("customer:read");
        Customer c = load(id);
        List<CustomerStoreLink> l = links.findByCustomerId(c.getId());
        return view(c, l, storeIndex(c.getCompanyId(), l));
    }

    @Transactional
    public CustomerView create(String fullName, String email, String phone, String notes) {
        access.require("customer:create");
        UUID companyId = access.requireCompanyId();
        requireEmailFree(companyId, email, null);
        Customer c = new Customer(companyId, fullName, email, phone, Customer.Source.INTERNAL);
        c.update(fullName, email, phone, notes, Customer.Status.ACTIVE);
        customers.save(c);
        audit.record("customer.created", "customer", c.getId(), "Created customer", Map.of());
        return view(c, List.of(), Map.of());
    }

    @Transactional
    public CustomerView update(UUID id, String fullName, String email, String phone, String notes, Customer.Status status, Long version) {
        access.require("customer:update");
        Customer c = load(id);
        if (c.getStatus() == Customer.Status.REDACTED) {
            throw ErpException.unprocessable("CUSTOMER_REDACTED", "Personal data of this customer was erased on request");
        }
        if (version == null || version.longValue() != c.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The customer was modified by someone else. Reload and try again.");
        }
        requireEmailFree(c.getCompanyId(), email, c.getId());
        c.update(fullName, email, phone, notes, status);
        customers.saveAndFlush(c);
        audit.record("customer.updated", "customer", c.getId(), "Updated customer", Map.of());
        return get(c.getId());
    }

    @Transactional
    public void delete(UUID id) {
        access.require("customer:delete");
        Customer c = load(id);
        if (!links.findByCustomerId(c.getId()).isEmpty()) {
            throw ErpException.unprocessable("CUSTOMER_SYNCED", "Customers synced from a store cannot be deleted; deactivate instead");
        }
        try {
            customers.delete(c);
            customers.flush();
        } catch (DataIntegrityViolationException e) {
            throw ErpException.conflict("CUSTOMER_IN_USE", "The customer is referenced by other records");
        }
        audit.record("customer.deleted", "customer", c.getId(), "Deleted customer", Map.of());
    }

    @Transactional(readOnly = true)
    public byte[] exportCsv(String q, UUID storeId) {
        access.require("customer:export");
        UUID companyId = access.requireCompanyId();
        var page = customers.search(companyId, q == null || q.isBlank() ? null : q.trim(), null, null, storeId,
                PageRequest.of(0, 50_000, Sort.by("fullName")));
        Csv csv = new Csv().row("full_name", "email", "phone", "source", "status", "created_at");
        page.getContent().forEach(c -> csv.row(c.getFullName(), c.getEmail(), c.getPhone(), c.getSource(), c.getStatus(), c.getCreatedAt()));
        audit.record("customer.exported", "customer", null, "Exported customers", Map.of("rows", page.getNumberOfElements()));
        return csv.bytes();
    }

    // ---------------------------------------------------------------- CustomerImport

    @Override
    @Transactional
    public UUID importFromStore(UUID companyId, UUID storeId, CustomerData data) {
        CustomerStoreLink link = links.findByStoreIdAndExternalId(storeId, data.externalId()).orElse(null);
        Customer customer;
        if (link != null) {
            customer = customers.findByIdAndCompanyId(link.getCustomerId(), companyId).orElseThrow();
            if (link.getRedactedAt() != null) return customer.getId();
        } else {
            String email = Customer.normalizeEmail(data.email());
            customer = email == null ? null : customers.findByCompanyIdAndEmail(companyId, email).orElse(null);
            if (customer == null) {
                customer = customers.save(new Customer(companyId, data.fullName(), email, data.phone(), Customer.Source.SHOPIFY));
            }
            link = new CustomerStoreLink(companyId, customer.getId(), storeId, data.externalId());
        }
        final UUID customerId = customer.getId();
        String email = Customer.normalizeEmail(data.email());
        boolean emailFree = email == null || customers.findByCompanyIdAndEmail(companyId, email)
                .map(c -> c.getId().equals(customerId)).orElse(true);
        customer.fillFromStore(data.fullName(), emailFree ? email : null, data.phone());
        customers.save(customer);
        link.apply(data.ordersCount(), data.amountSpent(), data.currency(), data.updatedAt());
        links.save(link);
        return customerId;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> customerIdForExternal(UUID storeId, String externalCustomerId) {
        if (externalCustomerId == null) return Optional.empty();
        return links.findByStoreIdAndExternalId(storeId, externalCustomerId).map(CustomerStoreLink::getCustomerId);
    }

    @Override
    @Transactional
    public Optional<UUID> redact(UUID companyId, UUID storeId, String externalCustomerId) {
        return links.findByStoreIdAndExternalId(storeId, externalCustomerId).filter(l -> l.getCompanyId().equals(companyId))
                .map(l -> redactLink(companyId, l));
    }

    @Override
    @Transactional
    public int redactStore(UUID companyId, UUID storeId) {
        int n = 0;
        for (CustomerStoreLink l : links.findByCompanyIdAndStoreId(companyId, storeId)) {
            if (l.getRedactedAt() == null) {
                redactLink(companyId, l);
                n++;
            }
        }
        return n;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> dataExport(UUID companyId, UUID storeId, String externalCustomerId) {
        return links.findByStoreIdAndExternalId(storeId, externalCustomerId).filter(l -> l.getCompanyId().equals(companyId))
                .flatMap(l -> customers.findByIdAndCompanyId(l.getCustomerId(), companyId).map(c -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("fullName", c.getFullName());
                    m.put("email", c.getEmail());
                    m.put("phone", c.getPhone());
                    m.put("notes", c.getNotes());
                    m.put("ordersCount", l.getOrdersCount());
                    m.put("amountSpent", l.getAmountSpent());
                    return m;
                }));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, String> names(UUID companyId, Collection<UUID> customerIds) {
        Map<UUID, String> out = new HashMap<>();
        if (customerIds == null || customerIds.isEmpty()) return out;
        customers.findByCompanyIdAndIdIn(companyId, customerIds).forEach(c -> out.put(c.getId(), c.getFullName()));
        return out;
    }

    // ----------------------------------------------------------------

    private UUID redactLink(UUID companyId, CustomerStoreLink link) {
        link.redact(Instant.now());
        links.save(link);
        Customer c = customers.findByIdAndCompanyId(link.getCustomerId(), companyId).orElseThrow();
        boolean otherActiveStores = links.findByCustomerId(c.getId()).stream()
                .anyMatch(o -> !o.getId().equals(link.getId()) && o.getRedactedAt() == null);
        if (!otherActiveStores && c.getSource() == Customer.Source.SHOPIFY) {
            c.redact();
            customers.save(c);
        }
        audit.recordFor(companyId, "customer.redacted", "customer", c.getId(), "Customer data redacted on store request",
                Map.of("storeId", link.getStoreId().toString(), "fullyRedacted", c.getStatus() == Customer.Status.REDACTED));
        return c.getId();
    }

    private void requireEmailFree(UUID companyId, String email, UUID self) {
        String e = Customer.normalizeEmail(email);
        if (e == null) return;
        customers.findByCompanyIdAndEmail(companyId, e).filter(c -> !c.getId().equals(self)).ifPresent(c -> {
            throw ErpException.conflict("CUSTOMER_EMAIL_TAKEN", "Another customer already uses this email");
        });
    }

    private Map<UUID, StoreDirectory.StoreInfo> storeIndex(UUID companyId, List<CustomerStoreLink> l) {
        return stores.findAll(companyId, l.stream().map(CustomerStoreLink::getStoreId).collect(Collectors.toSet()));
    }

    private Customer load(UUID id) {
        return customers.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("customer"));
    }

    private static CustomerView view(Customer c, List<CustomerStoreLink> l, Map<UUID, StoreDirectory.StoreInfo> storeIdx) {
        List<StoreLinkView> sv = l.stream().map(x -> {
            var s = storeIdx.get(x.getStoreId());
            return new StoreLinkView(x.getStoreId(), s == null ? null : s.name(), x.getExternalId(), x.getOrdersCount(),
                    x.getAmountSpent(), x.getCurrency(), x.getRedactedAt() != null);
        }).toList();
        long total = l.stream().mapToLong(CustomerStoreLink::getOrdersCount).sum();
        return new CustomerView(c.getId(), c.getFullName(), c.getEmail(), c.getPhone(), c.getSource().name(), c.getStatus().name(),
                c.getNotes(), sv, total, c.getVersion() == null ? 0 : c.getVersion(), c.getCreatedAt(), c.getUpdatedAt());
    }
}
