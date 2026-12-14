package com.inventory.service;

import com.inventory.exception.DataAccessException;
import com.inventory.exception.InsufficientStockException;
import com.inventory.exception.InvalidInputException;
import com.inventory.exception.ProductNotFoundException;
import com.inventory.model.AuditActionType;
import com.inventory.model.AuditLog;
import com.inventory.model.Product;
import com.inventory.repository.AuditLogRepository;
import com.inventory.repository.ProductRepository;
import com.inventory.util.DatabaseManager;
import com.inventory.util.InputValidator;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The single gateway for changing stock. Every stock change, whatever its origin
 * (restock, sale, count, damage, return), is written together with an AuditLog row
 * in the same database transaction.
 */
public class InventoryService {

    /** Result of a stock change: the updated product plus the audit entry that recorded it. */
    public record StockChange(Product product, AuditLog auditLog) {
    }

    private final DatabaseManager db;
    private final ProductRepository products;
    private final AuditLogRepository audits;

    public InventoryService(DatabaseManager db, ProductRepository products, AuditLogRepository audits) {
        this.db = db;
        this.products = products;
        this.audits = audits;
    }

    // ---------------------------------------------------------------- products

    public Product addProduct(String sku, String name, BigDecimal unitPrice,
                              int initialStock, int reorderLevel, String operatorName) {
        String cleanSku = InputValidator.requireSku(sku);
        String cleanName = InputValidator.requireNonBlank(name, "Name");
        String operator = InputValidator.requireNonBlank(operatorName, "Operator name");
        if (unitPrice == null || unitPrice.signum() < 0) {
            throw new InvalidInputException("Unit price cannot be negative.");
        }
        if (initialStock < 0) {
            throw new InvalidInputException("Initial stock cannot be negative.");
        }
        if (reorderLevel < 0) {
            throw new InvalidInputException("Reorder level cannot be negative.");
        }

        return db.executeInTransaction(c -> {
            if (products.findBySku(c, cleanSku).isPresent()) {
                throw new InvalidInputException("A product with SKU " + cleanSku + " already exists.");
            }
            Product created = products.insert(c, new Product(0, cleanSku, cleanName, unitPrice, 0, reorderLevel));
            if (initialStock == 0) {
                return created;
            }
            return applyStockChange(c, created, initialStock, AuditActionType.RESTOCK,
                    "Initial stock on product creation", operator).product();
        });
    }

    public Product updateProduct(long productId, String name, BigDecimal unitPrice, int reorderLevel) {
        String cleanName = InputValidator.requireNonBlank(name, "Name");
        if (unitPrice == null || unitPrice.signum() < 0) {
            throw new InvalidInputException("Unit price cannot be negative.");
        }
        if (reorderLevel < 0) {
            throw new InvalidInputException("Reorder level cannot be negative.");
        }
        return db.executeInTransaction(c -> {
            Product existing = load(c, productId);
            Product updated = new Product(existing.id(), existing.sku(), cleanName, unitPrice,
                    existing.stockQty(), reorderLevel);
            products.updateDetails(c, updated);
            return updated;
        });
    }

    public Product getProductById(long productId) {
        return db.executeRead(c -> load(c, productId));
    }

    /** Resolves a SKU first, then a numeric product id. */
    public Product findByIdOrSku(String reference) {
        String ref = InputValidator.requireNonBlank(reference, "Product ID or SKU");
        return db.executeRead(c -> {
            Optional<Product> bySku = products.findBySku(c, ref.toUpperCase(Locale.ROOT));
            if (bySku.isPresent()) {
                return bySku.get();
            }
            if (ref.matches("\\d{1,18}")) {
                Optional<Product> byId = products.findById(c, Long.parseLong(ref));
                if (byId.isPresent()) {
                    return byId.get();
                }
            }
            throw new ProductNotFoundException(ref);
        });
    }

    public List<Product> listProducts() {
        return db.executeRead(products::findAll);
    }

    /** Matches an exact numeric id plus any SKU/name containing the keyword. */
    public List<Product> searchProducts(String keyword) {
        String term = InputValidator.requireNonBlank(keyword, "Search term");
        return db.executeRead(c -> {
            Map<Long, Product> found = new LinkedHashMap<>();
            if (term.matches("\\d{1,18}")) {
                products.findById(c, Long.parseLong(term)).ifPresent(p -> found.put(p.id(), p));
            }
            for (Product p : products.search(c, term)) {
                found.putIfAbsent(p.id(), p);
            }
            return List.copyOf(found.values());
        });
    }

    public List<Product> getLowStockProducts() {
        return db.executeRead(products::findLowStock);
    }

    public long countProducts() {
        return db.executeRead(products::count);
    }

    // ------------------------------------------------------------ stock changes

    public AuditLog restock(long productId, int quantity, String reason, String operatorName) {
        requirePositive(quantity);
        return adjust(productId, quantity, AuditActionType.RESTOCK, reason, operatorName);
    }

    public AuditLog recordDamagedOrExpired(long productId, int quantity, String reason, String operatorName) {
        requirePositive(quantity);
        return adjust(productId, -quantity, AuditActionType.DAMAGED_EXPIRED, reason, operatorName);
    }

    public AuditLog recordReturn(long productId, int quantity, String reason, String operatorName) {
        requirePositive(quantity);
        return adjust(productId, quantity, AuditActionType.RETURN, reason, operatorName);
    }

    /** Signed adjustment (positive adds stock, negative removes it). */
    public AuditLog manualAdjustment(long productId, int delta, String reason, String operatorName) {
        if (delta == 0) {
            throw new InvalidInputException("Adjustment cannot be zero.");
        }
        return adjust(productId, delta, AuditActionType.MANUAL_ADJUSTMENT, reason, operatorName);
    }

    /**
     * Stock reconciliation: compares the physical count with the system quantity and logs the
     * discrepancy as a MANUAL_ADJUSTMENT. Returns empty when the counts already match.
     */
    public Optional<AuditLog> reconcileStock(long productId, int physicalCount, String operatorName) {
        if (physicalCount < 0) {
            throw new InvalidInputException("Physical count cannot be negative.");
        }
        String operator = InputValidator.requireNonBlank(operatorName, "Operator name");
        return db.executeInTransaction(c -> {
            Product product = load(c, productId);
            int delta = physicalCount - product.stockQty();
            if (delta == 0) {
                return Optional.<AuditLog>empty();
            }
            String reason = String.format("Physical count: system %d, counted %d (discrepancy %+d)",
                    product.stockQty(), physicalCount, delta);
            return Optional.of(applyStockChange(c, product, delta, AuditActionType.MANUAL_ADJUSTMENT,
                    reason, operator).auditLog());
        });
    }

    /**
     * Core primitive used by every stock change (including checkout, which calls it inside its own
     * transaction). Updates the quantity and writes the audit row on the supplied connection.
     */
    public StockChange applyStockChange(Connection connection, Product product, int delta,
                                        AuditActionType type, String reason, String operatorName) {
        int before = product.stockQty();
        int after = before + delta;
        if (after < 0) {
            throw new InsufficientStockException(product.sku(), -delta, before);
        }
        if (!products.updateStock(connection, product.id(), before, after)) {
            throw new DataAccessException("Stock for " + product.sku()
                    + " was modified concurrently; please retry.", null);
        }
        AuditLog log = audits.save(connection, new AuditLog(0, product.id(), product.sku(), type,
                before, after, delta, reason, operatorName, LocalDateTime.now()));
        return new StockChange(product.withStockQty(after), log);
    }

    // ------------------------------------------------------------------ audit

    public List<AuditLog> getAuditTrail(Long productId, AuditActionType actionType) {
        return db.executeRead(c -> audits.find(c, productId, actionType));
    }

    // ---------------------------------------------------------------- helpers

    private AuditLog adjust(long productId, int delta, AuditActionType type, String reason, String operatorName) {
        String cleanReason = InputValidator.requireNonBlank(reason, "Reason");
        String operator = InputValidator.requireNonBlank(operatorName, "Operator name");
        return db.executeInTransaction(c -> {
            Product product = load(c, productId);
            return applyStockChange(c, product, delta, type, cleanReason, operator).auditLog();
        });
    }

    private Product load(Connection connection, long productId) {
        return products.findById(connection, productId)
                .orElseThrow(() -> new ProductNotFoundException(String.valueOf(productId)));
    }

    private void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new InvalidInputException("Quantity must be greater than zero.");
        }
    }
}
