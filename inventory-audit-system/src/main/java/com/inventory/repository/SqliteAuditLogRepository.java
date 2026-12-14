package com.inventory.repository;

import com.inventory.exception.DataAccessException;
import com.inventory.model.AuditActionType;
import com.inventory.model.AuditLog;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class SqliteAuditLogRepository implements AuditLogRepository {

    private static final String COLUMNS =
            "audit_id, product_id, sku, action_type, qty_before, qty_after, delta, reason, operator_name, logged_at";

    @Override
    public AuditLog save(Connection connection, AuditLog log) {
        String sql = "INSERT INTO audit_log (product_id, sku, action_type, qty_before, qty_after, delta, "
                + "reason, operator_name, logged_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, log.productId());
            ps.setString(2, log.sku());
            ps.setString(3, log.actionType().name());
            ps.setInt(4, log.qtyBefore());
            ps.setInt(5, log.qtyAfter());
            ps.setInt(6, log.delta());
            ps.setString(7, log.reason());
            ps.setString(8, log.operatorName());
            ps.setString(9, log.timestamp().toString());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new DataAccessException("No id was generated for the audit log entry.", null);
                }
                return new AuditLog(keys.getLong(1), log.productId(), log.sku(), log.actionType(),
                        log.qtyBefore(), log.qtyAfter(), log.delta(), log.reason(), log.operatorName(),
                        log.timestamp());
            }
        } catch (SQLException e) {
            throw new DataAccessException("Failed to write audit log entry for " + log.sku(), e);
        }
    }

    @Override
    public List<AuditLog> find(Connection connection, Long productId, AuditActionType actionType) {
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM audit_log WHERE 1 = 1");
        List<Object> params = new ArrayList<>();
        if (productId != null) {
            sql.append(" AND product_id = ?");
            params.add(productId);
        }
        if (actionType != null) {
            sql.append(" AND action_type = ?");
            params.add(actionType.name());
        }
        sql.append(" ORDER BY audit_id");

        try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<AuditLog> logs = new ArrayList<>();
                while (rs.next()) {
                    logs.add(new AuditLog(
                            rs.getLong("audit_id"),
                            rs.getLong("product_id"),
                            rs.getString("sku"),
                            AuditActionType.valueOf(rs.getString("action_type")),
                            rs.getInt("qty_before"),
                            rs.getInt("qty_after"),
                            rs.getInt("delta"),
                            rs.getString("reason"),
                            rs.getString("operator_name"),
                            LocalDateTime.parse(rs.getString("logged_at"))));
                }
                return logs;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Failed to read the audit log", e);
        }
    }
}
