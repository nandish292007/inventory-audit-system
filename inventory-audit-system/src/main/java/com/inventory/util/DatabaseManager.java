package com.inventory.util;

import com.inventory.exception.DataAccessException;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.function.Function;

/**
 * Owns the SQLite connection URL, creates the schema on startup and provides a small
 * unit-of-work API. All writes go through {@link #executeInTransaction(Function)} so a
 * failure anywhere rolls back every change made in that unit of work.
 */
public class DatabaseManager {

    private static final List<String> SCHEMA = List.of(
            """
            CREATE TABLE IF NOT EXISTS product (
                id            INTEGER PRIMARY KEY AUTOINCREMENT,
                sku           TEXT    NOT NULL UNIQUE,
                name          TEXT    NOT NULL,
                unit_price    TEXT    NOT NULL,
                stock_qty     INTEGER NOT NULL CHECK (stock_qty >= 0),
                reorder_level INTEGER NOT NULL CHECK (reorder_level >= 0)
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS audit_log (
                audit_id      INTEGER PRIMARY KEY AUTOINCREMENT,
                product_id    INTEGER NOT NULL REFERENCES product(id),
                sku           TEXT    NOT NULL,
                action_type   TEXT    NOT NULL,
                qty_before    INTEGER NOT NULL,
                qty_after     INTEGER NOT NULL,
                delta         INTEGER NOT NULL,
                reason        TEXT    NOT NULL,
                operator_name TEXT    NOT NULL,
                logged_at     TEXT    NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS sale_transaction (
                transaction_id  INTEGER PRIMARY KEY AUTOINCREMENT,
                created_at      TEXT NOT NULL,
                operator_name   TEXT NOT NULL,
                subtotal        TEXT NOT NULL,
                discount_amount TEXT NOT NULL,
                tax_rate        TEXT NOT NULL,
                tax_amount      TEXT NOT NULL,
                total_amount    TEXT NOT NULL,
                amount_paid     TEXT NOT NULL,
                change_due      TEXT NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS transaction_item (
                item_id        INTEGER PRIMARY KEY AUTOINCREMENT,
                transaction_id INTEGER NOT NULL REFERENCES sale_transaction(transaction_id),
                product_id     INTEGER NOT NULL REFERENCES product(id),
                sku            TEXT    NOT NULL,
                name           TEXT    NOT NULL,
                unit_price     TEXT    NOT NULL,
                quantity       INTEGER NOT NULL CHECK (quantity > 0),
                line_total     TEXT    NOT NULL
            )
            """,
            "CREATE INDEX IF NOT EXISTS idx_audit_product ON audit_log(product_id)",
            "CREATE INDEX IF NOT EXISTS idx_audit_action ON audit_log(action_type)",
            "CREATE INDEX IF NOT EXISTS idx_item_txn ON transaction_item(transaction_id)",
            // The audit trail is append-only: the database itself refuses edits and deletions.
            """
            CREATE TRIGGER IF NOT EXISTS audit_log_no_update BEFORE UPDATE ON audit_log
            BEGIN SELECT RAISE(ABORT, 'audit_log is immutable: updates are not allowed'); END
            """,
            """
            CREATE TRIGGER IF NOT EXISTS audit_log_no_delete BEFORE DELETE ON audit_log
            BEGIN SELECT RAISE(ABORT, 'audit_log is immutable: deletes are not allowed'); END
            """
    );

    private final String url;

    public DatabaseManager(String jdbcUrl) {
        this.url = jdbcUrl;
        initializeSchema();
    }

    public Connection getConnection() {
        try {
            Connection connection = DriverManager.getConnection(url);
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA foreign_keys = ON");
            }
            return connection;
        } catch (SQLException e) {
            throw new DataAccessException("Could not open the database connection.", e);
        }
    }

    /** Runs read-only work on a fresh connection. */
    public <T> T executeRead(Function<Connection, T> work) {
        try (Connection connection = getConnection()) {
            return work.apply(connection);
        } catch (SQLException e) {
            throw new DataAccessException("Database read failed.", e);
        }
    }

    /** Runs work atomically: commit on success, rollback on any exception. */
    public <T> T executeInTransaction(Function<Connection, T> work) {
        try (Connection connection = getConnection()) {
            connection.setAutoCommit(false);
            try {
                T result = work.apply(connection);
                connection.commit();
                return result;
            } catch (RuntimeException e) {
                rollbackQuietly(connection);
                throw e;
            } catch (SQLException e) {
                rollbackQuietly(connection);
                throw new DataAccessException("Database transaction failed.", e);
            }
        } catch (SQLException e) {
            throw new DataAccessException("Database transaction could not be managed.", e);
        }
    }

    private void initializeSchema() {
        try (Connection connection = getConnection(); Statement st = connection.createStatement()) {
            for (String ddl : SCHEMA) {
                st.execute(ddl);
            }
        } catch (SQLException e) {
            throw new DataAccessException("Could not initialise the database schema.", e);
        }
    }

    private void rollbackQuietly(Connection connection) {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // The original failure is the one worth reporting.
        }
    }
}
