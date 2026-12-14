package com.inventory.repository;

import com.inventory.exception.DataAccessException;
import com.inventory.model.Product;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class SqliteProductRepository implements ProductRepository {

    private static final String COLUMNS = "id, sku, name, unit_price, stock_qty, reorder_level";

    @Override
    public Product insert(Connection connection, Product product) {
        String sql = "INSERT INTO product (sku, name, unit_price, stock_qty, reorder_level) VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, product.sku());
            ps.setString(2, product.name());
            ps.setString(3, product.unitPrice().toPlainString());
            ps.setInt(4, product.stockQty());
            ps.setInt(5, product.reorderLevel());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new DataAccessException("No id was generated for product " + product.sku(), null);
                }
                return new Product(keys.getLong(1), product.sku(), product.name(), product.unitPrice(),
                        product.stockQty(), product.reorderLevel());
            }
        } catch (SQLException e) {
            throw new DataAccessException("Failed to insert product " + product.sku(), e);
        }
    }

    @Override
    public void updateDetails(Connection connection, Product product) {
        String sql = "UPDATE product SET name = ?, unit_price = ?, reorder_level = ? WHERE id = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, product.name());
            ps.setString(2, product.unitPrice().toPlainString());
            ps.setInt(3, product.reorderLevel());
            ps.setLong(4, product.id());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Failed to update product " + product.sku(), e);
        }
    }

    @Override
    public boolean updateStock(Connection connection, long productId, int expectedQty, int newQty) {
        String sql = "UPDATE product SET stock_qty = ? WHERE id = ? AND stock_qty = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, newQty);
            ps.setLong(2, productId);
            ps.setInt(3, expectedQty);
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new DataAccessException("Failed to update stock for product id " + productId, e);
        }
    }

    @Override
    public Optional<Product> findById(Connection connection, long id) {
        return query(connection, "SELECT " + COLUMNS + " FROM product WHERE id = ?", id)
                .stream().findFirst();
    }

    @Override
    public Optional<Product> findBySku(Connection connection, String sku) {
        return query(connection, "SELECT " + COLUMNS + " FROM product WHERE sku = ?", sku)
                .stream().findFirst();
    }

    @Override
    public List<Product> findAll(Connection connection) {
        return query(connection, "SELECT " + COLUMNS + " FROM product ORDER BY name COLLATE NOCASE");
    }

    @Override
    public List<Product> search(Connection connection, String keyword) {
        String pattern = "%" + keyword + "%";
        return query(connection,
                "SELECT " + COLUMNS + " FROM product WHERE sku LIKE ? OR name LIKE ? ORDER BY name COLLATE NOCASE",
                pattern, pattern);
    }

    @Override
    public List<Product> findLowStock(Connection connection) {
        return query(connection,
                "SELECT " + COLUMNS + " FROM product WHERE stock_qty <= reorder_level ORDER BY stock_qty, name");
    }

    @Override
    public long count(Connection connection) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM product");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            throw new DataAccessException("Failed to count products", e);
        }
    }

    private List<Product> query(Connection connection, String sql, Object... params) {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<Product> products = new ArrayList<>();
                while (rs.next()) {
                    products.add(map(rs));
                }
                return products;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Failed to query products", e);
        }
    }

    private Product map(ResultSet rs) throws SQLException {
        return new Product(
                rs.getLong("id"),
                rs.getString("sku"),
                rs.getString("name"),
                new BigDecimal(rs.getString("unit_price")),
                rs.getInt("stock_qty"),
                rs.getInt("reorder_level"));
    }
}
