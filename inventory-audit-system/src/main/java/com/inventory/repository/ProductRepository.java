package com.inventory.repository;

import com.inventory.model.Product;

import java.sql.Connection;
import java.util.List;
import java.util.Optional;

/**
 * Every method takes the Connection of the surrounding unit of work, so services decide
 * transaction boundaries (see DatabaseManager).
 */
public interface ProductRepository {

    Product insert(Connection connection, Product product);

    void updateDetails(Connection connection, Product product);

    /** Optimistic stock update; returns false if the stock no longer equals expectedQty. */
    boolean updateStock(Connection connection, long productId, int expectedQty, int newQty);

    Optional<Product> findById(Connection connection, long id);

    Optional<Product> findBySku(Connection connection, String sku);

    List<Product> findAll(Connection connection);

    List<Product> search(Connection connection, String keyword);

    List<Product> findLowStock(Connection connection);

    long count(Connection connection);
}
