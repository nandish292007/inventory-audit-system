package com.inventory;

import com.inventory.model.Product;
import com.inventory.repository.AuditLogRepository;
import com.inventory.repository.ProductRepository;
import com.inventory.repository.SqliteAuditLogRepository;
import com.inventory.repository.SqliteProductRepository;
import com.inventory.repository.SqliteTransactionRepository;
import com.inventory.repository.TransactionRepository;
import com.inventory.service.InventoryService;
import com.inventory.service.ReportService;
import com.inventory.service.TransactionService;
import com.inventory.util.DatabaseManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;

/** Gives every test a fresh, isolated SQLite database file. */
abstract class TestBase {

    @TempDir
    Path tempDir;

    DatabaseManager db;
    InventoryService inventory;
    TransactionService transactions;
    ReportService reports;

    @BeforeEach
    void initServices() {
        db = new DatabaseManager("jdbc:sqlite:" + tempDir.resolve("test.db"));
        ProductRepository productRepo = new SqliteProductRepository();
        AuditLogRepository auditRepo = new SqliteAuditLogRepository();
        TransactionRepository txnRepo = new SqliteTransactionRepository();
        inventory = new InventoryService(db, productRepo, auditRepo);
        transactions = new TransactionService(db, productRepo, txnRepo, inventory);
        reports = new ReportService(db, productRepo, auditRepo, txnRepo);
    }

    Product newProduct(String sku, String price, int stock, int reorder) {
        return inventory.addProduct(sku, "Item " + sku, new BigDecimal(price), stock, reorder, "tester");
    }
}
