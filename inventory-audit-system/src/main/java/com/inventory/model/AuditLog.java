package com.inventory.model;

import java.time.LocalDateTime;
import java.util.Objects;

/** Immutable record of a single stock change. */
public record AuditLog(long auditId,
                       long productId,
                       String sku,
                       AuditActionType actionType,
                       int qtyBefore,
                       int qtyAfter,
                       int delta,
                       String reason,
                       String operatorName,
                       LocalDateTime timestamp) {

    public AuditLog {
        Objects.requireNonNull(sku, "sku");
        Objects.requireNonNull(actionType, "actionType");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(operatorName, "operatorName");
        Objects.requireNonNull(timestamp, "timestamp");
        if (qtyAfter - qtyBefore != delta) {
            throw new IllegalArgumentException("delta must equal qtyAfter - qtyBefore");
        }
    }
}
