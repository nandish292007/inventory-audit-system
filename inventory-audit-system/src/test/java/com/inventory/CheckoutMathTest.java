package com.inventory;

import com.inventory.exception.InvalidInputException;
import com.inventory.model.CartItem;
import com.inventory.model.Product;
import com.inventory.model.Transaction;
import com.inventory.service.ReportService;
import com.inventory.service.TransactionService;
import com.inventory.service.TransactionService.PriceBreakdown;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CheckoutMathTest extends TestBase {

    @Test
    void taxAndDiscountAreCalculatedWithBigDecimal() {
        PriceBreakdown b = TransactionService.calculate(
                new BigDecimal("100.00"), new BigDecimal("10.00"), new BigDecimal("0.08"));

        assertEquals(new BigDecimal("90.00"), b.taxableAmount());
        assertEquals(new BigDecimal("7.20"), b.taxAmount());
        assertEquals(new BigDecimal("97.20"), b.totalAmount());
    }

    @Test
    void taxUsesHalfUpRounding() {
        // 0.10 * 0.05 = 0.005 -> 0.01 under HALF_UP
        PriceBreakdown b = TransactionService.calculate(
                new BigDecimal("0.10"), BigDecimal.ZERO, new BigDecimal("0.05"));

        assertEquals(new BigDecimal("0.01"), b.taxAmount());
        assertEquals(new BigDecimal("0.11"), b.totalAmount());
    }

    @Test
    void noTaxNoDiscountKeepsScaleTwo() {
        PriceBreakdown b = TransactionService.calculate(new BigDecimal("12"), BigDecimal.ZERO, BigDecimal.ZERO);

        assertEquals(new BigDecimal("12.00"), b.totalAmount());
        assertEquals(2, b.totalAmount().scale());
        assertEquals(2, b.taxAmount().scale());
    }

    @Test
    void discountLargerThanSubtotalIsRejected() {
        assertThrows(InvalidInputException.class, () -> TransactionService.calculate(
                new BigDecimal("5.00"), new BigDecimal("5.01"), new BigDecimal("0.10")));
    }

    @Test
    void invalidTaxRateIsRejected() {
        assertThrows(InvalidInputException.class, () -> TransactionService.calculate(
                new BigDecimal("5.00"), BigDecimal.ZERO, new BigDecimal("1.50")));
    }

    @Test
    void fullCheckoutComputesTotalsAndChangeDue() {
        Product a = newProduct("M1", "19.99", 10, 2);
        Product b = newProduct("M2", "5.50", 5, 1);

        // subtotal 39.98 + 16.50 = 56.48; discount 6.48 -> 50.00; tax 10% = 5.00; total 55.00
        Transaction t = transactions.checkout(List.of(CartItem.of(a, 2), CartItem.of(b, 3)),
                new BigDecimal("0.10"), new BigDecimal("6.48"), new BigDecimal("60.00"), "tester");

        assertEquals(new BigDecimal("56.48"), t.subtotal());
        assertEquals(new BigDecimal("6.48"), t.discountAmount());
        assertEquals(new BigDecimal("5.00"), t.taxAmount());
        assertEquals(new BigDecimal("55.00"), t.totalAmount());
        assertEquals(new BigDecimal("60.00"), t.amountPaid());
        assertEquals(new BigDecimal("5.00"), t.changeDue());
        assertEquals(2, t.items().size());
        assertEquals(8, inventory.getProductById(a.id()).stockQty());
        assertEquals(2, inventory.getProductById(b.id()).stockQty());
    }

    @Test
    void exactPaymentGivesZeroChange() {
        Product a = newProduct("E1", "10.00", 5, 1);

        Transaction t = transactions.checkout(List.of(CartItem.of(a, 1)),
                new BigDecimal("0.10"), BigDecimal.ZERO, new BigDecimal("11.00"), "tester");

        assertEquals(new BigDecimal("11.00"), t.totalAmount());
        assertEquals(new BigDecimal("0.00"), t.changeDue());
    }

    @Test
    void salesSummaryAggregatesPersistedTransactions() {
        Product a = newProduct("R1", "19.99", 10, 2);
        Product b = newProduct("R2", "5.50", 5, 1);
        transactions.checkout(List.of(CartItem.of(a, 2), CartItem.of(b, 3)),
                new BigDecimal("0.10"), new BigDecimal("6.48"), new BigDecimal("60.00"), "tester");

        ReportService.SalesSummary s = reports.salesSummary();

        assertEquals(1, s.totalTransactions());
        assertEquals(5, s.totalUnitsSold());
        assertEquals(new BigDecimal("55.00"), s.grossRevenue());
        assertEquals(new BigDecimal("5.00"), s.taxCollected());
        assertEquals(new BigDecimal("6.48"), s.discountsGiven());
        assertEquals(new BigDecimal("50.00"), s.netRevenue());
    }
}
