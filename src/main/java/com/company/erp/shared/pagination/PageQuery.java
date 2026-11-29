package com.company.erp.shared.pagination;

import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import com.company.erp.shared.exceptions.ErpException;

/**
 * Builds a safe {@link Pageable} from raw request parameters. Sorting is restricted to an allowlist that
 * maps API field names to entity properties, preventing arbitrary property access through sort parameters.
 */
public final class PageQuery {

    public static final int MAX_SIZE = 100;

    private PageQuery() {
    }

    /**
     * @param sort format {@code field} or {@code field,asc|desc}
     */
    public static Pageable of(Integer page, Integer size, String sort, Map<String, String> allowedSorts, Sort defaultSort) {
        int p = page == null || page < 0 ? 0 : page;
        int s = size == null || size < 1 ? 20 : Math.min(size, MAX_SIZE);
        Sort resolved = defaultSort;
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String property = allowedSorts.get(parts[0].trim());
            if (property == null) {
                throw ErpException.badRequest("INVALID_SORT", "Unsupported sort field: " + parts[0].trim());
            }
            Sort.Direction direction = parts.length > 1 && parts[1].trim().equalsIgnoreCase("desc")
                    ? Sort.Direction.DESC : Sort.Direction.ASC;
            resolved = Sort.by(direction, property);
        }
        return PageRequest.of(p, s, resolved);
    }
}
