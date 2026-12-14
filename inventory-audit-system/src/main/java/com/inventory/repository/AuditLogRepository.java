package com.inventory.repository;

import com.inventory.model.AuditActionType;
import com.inventory.model.AuditLog;

import java.sql.Connection;
import java.util.List;

/** Append-only: there is intentionally no update or delete operation. */
public interface AuditLogRepository {

    AuditLog save(Connection connection, AuditLog log);

    /** Either filter may be null; results are in chronological order. */
    List<AuditLog> find(Connection connection, Long productId, AuditActionType actionType);
}
