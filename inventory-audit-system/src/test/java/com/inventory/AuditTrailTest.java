package com.inventory;

import com.inventory.exception.InsufficientStockException;
import com.inventory.model.AuditActionType;
import com.inventory.model.AuditLog;
import com.inventory.model.CartItem;
import com.inventory.model.Product;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditTrailTest extends TestBase {

    @Test
    void addingProductWithInitialStockLogsRestock() {
        Product p = newProduct("A1", "2.00", 10, 3);

        List<AuditLog> logs = inventory.getAuditTrail(p.id(), null);
        assertEquals(1, logs.size());
        AuditLog log = logs.get(0);
        assertEquals(AuditActionType.RESTOCK, log.actionType());
        assertEquals(0, log.qtyBefore());
        assertEquals(10, log.qtyAfter());
        assertEquals(10, log.delta());
        assertEquals("A1", log.sku());
    }

    @Test
    void restockCreatesAuditLogWithBeforeAfterAndDelta() {
        Product p = newProduct("A2", "2.00", 10, 3);

        AuditLog log = inventory.restock(p.id(), 5, "Supplier delivery", "alice");

        assertEquals(AuditActionType.RESTOCK, log.actionType());
        assertEquals(10, log.qtyBefore());
        assertEquals(15, log.qtyAfter());
        assertEquals(5, log.delta());
        assertEquals("Supplier delivery", log.reason());
        assertEquals("alice", log.operatorName());
        assertEquals(15, inventory.getProductById(p.id()).stockQty());
    }

    @Test
    void saleCreatesOneAuditLogPerItem() {
        Product a = newProduct("S1", "5.00", 10, 2);
        Product b = newProduct("S2", "3.00", 8, 2);

        transactions.checkout(List.of(CartItem.of(a, 3), CartItem.of(b, 2)),
                new BigDecimal("0.0800"), BigDecimal.ZERO, new BigDecimal("100.00"), "bob");

        List<AuditLog> sales = inventory.getAuditTrail(null, AuditActionType.SALE);
        assertEquals(2, sales.size());
        AuditLog first = sales.get(0);
        assertEquals("S1", first.sku());
        assertEquals(10, first.qtyBefore());
        assertEquals(7, first.qtyAfter());
        assertEquals(-3, first.delta());
        assertEquals("bob", first.operatorName());
        assertTrue(first.reason().startsWith("Sale receipt #"));
        assertEquals(7, inventory.getProductById(a.id()).stockQty());
        assertEquals(6, inventory.getProductById(b.id()).stockQty());
    }

    @Test
    void physicalCountLogsDiscrepancyAsManualAdjustment() {
        Product p = newProduct("C1", "1.00", 20, 5);

        Optional<AuditLog> result = inventory.reconcileStock(p.id(), 17, "carol");

        assertTrue(result.isPresent());
        AuditLog log = result.get();
        assertEquals(AuditActionType.MANUAL_ADJUSTMENT, log.actionType());
        assertEquals(20, log.qtyBefore());
        assertEquals(17, log.qtyAfter());
        assertEquals(-3, log.delta());
        assertTrue(log.reason().contains("counted 17"));
        assertEquals(17, inventory.getProductById(p.id()).stockQty());
    }

    @Test
    void physicalCountThatMatchesCreatesNoAuditEntry() {
        Product p = newProduct("C2", "1.00", 20, 5);
        int before = inventory.getAuditTrail(p.id(), null).size();

        Optional<AuditLog> result = inventory.reconcileStock(p.id(), 20, "carol");

        assertTrue(result.isEmpty());
        assertEquals(before, inventory.getAuditTrail(p.id(), null).size());
    }

    @Test
    void damagedAndReturnAreLoggedWithTheirOwnTypes() {
        Product p = newProduct("D1", "1.00", 10, 2);

        AuditLog damaged = inventory.recordDamagedOrExpired(p.id(), 4, "Expired", "dan");
        AuditLog returned = inventory.recordReturn(p.id(), 1, "Customer return", "dan");

        assertEquals(AuditActionType.DAMAGED_EXPIRED, damaged.actionType());
        assertEquals(-4, damaged.delta());
        assertEquals(AuditActionType.RETURN, returned.actionType());
        assertEquals(6, returned.qtyBefore());
        assertEquals(7, returned.qtyAfter());
    }

    @Test
    void stockCannotGoNegativeAndFailedChangeLeavesNoAuditEntry() {
        Product p = newProduct("N1", "1.00", 3, 1);
        int logsBefore = inventory.getAuditTrail(p.id(), null).size();

        assertThrows(InsufficientStockException.class,
                () -> inventory.recordDamagedOrExpired(p.id(), 99, "Oops", "eve"));

        assertEquals(3, inventory.getProductById(p.id()).stockQty());
        assertEquals(logsBefore, inventory.getAuditTrail(p.id(), null).size());
    }
}
