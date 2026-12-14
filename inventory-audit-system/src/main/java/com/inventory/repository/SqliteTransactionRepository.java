package com.inventory.repository;

import com.inventory.exception.DataAccessException;
import com.inventory.model.Transaction;
import com.inventory.model.TransactionItem;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class SqliteTransactionRepository implements TransactionRepository {

    private static final String HEADER_COLUMNS = "transaction_id, created_at, operator_name, subtotal, "
            + "discount_amount, tax_rate, tax_amount, total_amount, amount_paid, change_due";

    @Override
    public Transaction save(Connection connection, Transaction txn) {
        String headerSql = "INSERT INTO sale_transaction (created_at, operator_name, subtotal, discount_amount, "
                + "tax_rate, tax_amount, total_amount, amount_paid, change_due) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        String itemSql = "INSERT INTO transaction_item (transaction_id, product_id, sku, name, unit_price, "
                + "quantity, line_total) VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(headerSql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, txn.timestamp().toString());
            ps.setString(2, txn.operatorName());
            ps.setString(3, txn.subtotal().toPlainString());
            ps.setString(4, txn.discountAmount().toPlainString());
            ps.setString(5, txn.taxRate().toPlainString());
            ps.setString(6, txn.taxAmount().toPlainString());
            ps.setString(7, txn.totalAmount().toPlainString());
            ps.setString(8, txn.amountPaid().toPlainString());
            ps.setString(9, txn.changeDue().toPlainString());
            ps.executeUpdate();

            long transactionId;
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new DataAccessException("No id was generated for the transaction.", null);
                }
                transactionId = keys.getLong(1);
            }

            List<TransactionItem> savedItems = new ArrayList<>();
            try (PreparedStatement ips = connection.prepareStatement(itemSql, Statement.RETURN_GENERATED_KEYS)) {
                for (TransactionItem item : txn.items()) {
                    ips.setLong(1, transactionId);
                    ips.setLong(2, item.productId());
                    ips.setString(3, item.sku());
                    ips.setString(4, item.name());
                    ips.setString(5, item.unitPrice().toPlainString());
                    ips.setInt(6, item.quantity());
                    ips.setString(7, item.lineTotal().toPlainString());
                    ips.executeUpdate();
                    try (ResultSet keys = ips.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new DataAccessException("No id was generated for a transaction item.", null);
                        }
                        savedItems.add(new TransactionItem(keys.getLong(1), item.productId(), item.sku(),
                                item.name(), item.unitPrice(), item.quantity(), item.lineTotal()));
                    }
                }
            }
            return new Transaction(transactionId, txn.timestamp(), txn.operatorName(), savedItems,
                    txn.subtotal(), txn.discountAmount(), txn.taxRate(), txn.taxAmount(),
                    txn.totalAmount(), txn.amountPaid(), txn.changeDue());
        } catch (SQLException e) {
            throw new DataAccessException("Failed to save the transaction", e);
        }
    }

    @Override
    public Optional<Transaction> findById(Connection connection, long transactionId) {
        List<Transaction> headers = readHeaders(connection,
                "SELECT " + HEADER_COLUMNS + " FROM sale_transaction WHERE transaction_id = ?", transactionId);
        return headers.stream().findFirst().map(t -> t.withItems(readItems(connection, t.transactionId())));
    }

    @Override
    public List<Transaction> findAll(Connection connection) {
        List<Transaction> headers = readHeaders(connection,
                "SELECT " + HEADER_COLUMNS + " FROM sale_transaction ORDER BY transaction_id");
        List<Transaction> result = new ArrayList<>();
        for (Transaction header : headers) {
            result.add(header.withItems(readItems(connection, header.transactionId())));
        }
        return result;
    }

    private List<Transaction> readHeaders(Connection connection, String sql, Object... params) {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<Transaction> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(new Transaction(
                            rs.getLong("transaction_id"),
                            LocalDateTime.parse(rs.getString("created_at")),
                            rs.getString("operator_name"),
                            List.of(),
                            new BigDecimal(rs.getString("subtotal")),
                            new BigDecimal(rs.getString("discount_amount")),
                            new BigDecimal(rs.getString("tax_rate")),
                            new BigDecimal(rs.getString("tax_amount")),
                            new BigDecimal(rs.getString("total_amount")),
                            new BigDecimal(rs.getString("amount_paid")),
                            new BigDecimal(rs.getString("change_due"))));
                }
                return list;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Failed to read transactions", e);
        }
    }

    private List<TransactionItem> readItems(Connection connection, long transactionId) {
        String sql = "SELECT item_id, product_id, sku, name, unit_price, quantity, line_total "
                + "FROM transaction_item WHERE transaction_id = ? ORDER BY item_id";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setLong(1, transactionId);
            try (ResultSet rs = ps.executeQuery()) {
                List<TransactionItem> items = new ArrayList<>();
                while (rs.next()) {
                    items.add(new TransactionItem(
                            rs.getLong("item_id"),
                            rs.getLong("product_id"),
                            rs.getString("sku"),
                            rs.getString("name"),
                            new BigDecimal(rs.getString("unit_price")),
                            rs.getInt("quantity"),
                            new BigDecimal(rs.getString("line_total"))));
                }
                return items;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Failed to read transaction items", e);
        }
    }
}
