package com.inventory;

import com.inventory.exception.DataAccessException;
import com.inventory.exception.InsufficientPaymentException;
import com.inventory.exception.InsufficientStockException;
import com.inventory.exception.InvalidInputException;
import com.inventory.exception.ProductNotFoundException;
import com.inventory.model.AuditActionType;
import com.inventory.model.CartItem;
import com.inventory.model.Product;
import com.inventory.util.MoneyUtil;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckoutFailureTest extends TestBase {

    private static final BigDecimal TAX = new BigDecimal("0.0800");

    @Test
    void insufficientStockIsRejectedAndNothingChanges() {
        Product p = newProduct("F1", "4.00", 2, 1);

        InsufficientStockException ex = assertThrows(InsufficientStockException.class,
                () -> transactions.checkout(List.of(CartItem.of(p, 5)), TAX, MoneyUtil.ZERO,
                        new BigDecimal("100.00"), "tester"));

        assertEquals("F1", ex.getSku());
        assertEquals(5, ex.getRequested());
        assertEquals(2, ex.getAvailable());
        assertEquals(2, inventory.getProductById(p.id()).stockQty());
        assertEquals(0, reports.salesSummary().totalTransactions());
        assertTrue(inventory.getAuditTrail(null, AuditActionType.SALE).isEmpty());
    }

    @Test
    void oneShortLineBlocksTheWholeCartAndLeavesOtherItemsUntouched() {
        Product plenty = newProduct("P1", "2.00", 10, 1);
        Product scarce = newProduct("P2", "2.00", 1, 1);

        assertThrows(InsufficientStockException.class,
                () -> transactions.checkout(List.of(CartItem.of(plenty, 3), CartItem.of(scarce, 1),
                                new CartItem(scarce.id(), "P2", "Item P2", scarce.unitPrice(), 1)),
                        TAX, MoneyUtil.ZERO, new BigDecimal("100.00"), "tester"));

        assertEquals(10, inventory.getProductById(plenty.id()).stockQty());
        assertEquals(1, inventory.getProductById(scarce.id()).stockQty());
    }

    @Test
    void insufficientPaymentIsRejectedAndNothingChanges() {
        Product p = newProduct("F2", "10.00", 5, 1);

        InsufficientPaymentException ex = assertThrows(InsufficientPaymentException.class,
                () -> transactions.checkout(List.of(CartItem.of(p, 2)), TAX, MoneyUtil.ZERO,
                        new BigDecimal("10.00"), "tester"));

        assertEquals(new BigDecimal("21.60"), ex.getRequired());
        assertEquals(new BigDecimal("10.00"), ex.getPaid());
        assertEquals(5, inventory.getProductById(p.id()).stockQty());
        assertEquals(0, reports.salesSummary().totalTransactions());
        assertTrue(inventory.getAuditTrail(null, AuditActionType.SALE).isEmpty());
    }

    @Test
    void unknownProductIsRejected() {
        CartItem ghost = new CartItem(9999, "GHOST", "Ghost", new BigDecimal("1.00"), 1);

        assertThrows(ProductNotFoundException.class,
                () -> transactions.checkout(List.of(ghost), TAX, MoneyUtil.ZERO,
                        new BigDecimal("5.00"), "tester"));
    }

    @Test
    void emptyCartIsRejected() {
        assertThrows(InvalidInputException.class,
                () -> transactions.checkout(List.of(), TAX, MoneyUtil.ZERO, new BigDecimal("5.00"), "tester"));
    }

    @Test
    void failureInTheMiddleOfCheckoutRollsBackEverything() throws Exception {
        Product good = newProduct("GOOD", "5.00", 10, 2);
        Product bad = newProduct("BAD", "7.00", 10, 2);
        // Simulate a database failure while the second SALE audit row is written.
        try (Connection c = db.getConnection(); Statement st = c.createStatement()) {
            st.execute("CREATE TRIGGER fail_bad_sale BEFORE INSERT ON audit_log "
                    + "WHEN NEW.sku = 'BAD' AND NEW.action_type = 'SALE' "
                    + "BEGIN SELECT RAISE(ABORT, 'simulated failure'); END");
        }

        List<CartItem> cart = List.of(CartItem.of(good, 2), CartItem.of(bad, 1));
        assertThrows(DataAccessException.class,
                () -> transactions.checkout(cart, TAX, MoneyUtil.ZERO, new BigDecimal("100.00"), "tester"));

        // The first line's stock deduction, its audit row and the transaction rows were all rolled back.
        assertEquals(10, inventory.getProductById(good.id()).stockQty());
        assertEquals(10, inventory.getProductById(bad.id()).stockQty());
        assertEquals(0, reports.salesSummary().totalTransactions());
        assertTrue(inventory.getAuditTrail(null, AuditActionType.SALE).isEmpty());
    }

    @Test
    void auditLogCannotBeUpdatedOrDeleted() throws Exception {
        newProduct("IMM", "1.00", 5, 1);

        try (Connection c = db.getConnection(); Statement st = c.createStatement()) {
            assertThrows(SQLException.class, () -> st.executeUpdate("UPDATE audit_log SET reason = 'tampered'"));
            assertThrows(SQLException.class, () -> st.executeUpdate("DELETE FROM audit_log"));
        }
        assertEquals(1, inventory.getAuditTrail(null, null).size());
    }
}
