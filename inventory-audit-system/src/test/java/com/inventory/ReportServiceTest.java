package com.inventory;

import com.inventory.model.AuditActionType;
import com.inventory.model.AuditLog;
import com.inventory.model.Product;
import com.inventory.service.ReportService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportServiceTest extends TestBase {

    @Test
    void lowStockIncludesItemsAtOrBelowReorderLevel() {
        newProduct("L1", "1.00", 5, 5);   // equal -> low
        newProduct("L2", "1.00", 2, 5);   // below -> low
        newProduct("L3", "1.00", 6, 5);   // above -> fine

        List<String> skus = reports.lowStockReport().stream().map(Product::sku).toList();

        assertEquals(List.of("L2", "L1"), skus);
    }

    @Test
    void shrinkageCountsDamagedAndNegativeAdjustmentsOnly() {
        Product p = newProduct("SH1", "2.50", 50, 5);
        inventory.recordDamagedOrExpired(p.id(), 3, "Expired", "tester");
        inventory.manualAdjustment(p.id(), -2, "Count error", "tester");
        inventory.manualAdjustment(p.id(), 4, "Found extra", "tester");
        inventory.restock(p.id(), 10, "Delivery", "tester");

        ReportService.ShrinkageReport report = reports.shrinkageReport(null);

        assertEquals(2, report.entries().size());
        assertEquals(5, report.totalUnitsLost());
        assertEquals(new BigDecimal("12.50"), report.estimatedLossValue());
    }

    @Test
    void isShrinkageClassifiesEntries() {
        Product p = newProduct("SH2", "1.00", 20, 2);
        AuditLog loss = inventory.manualAdjustment(p.id(), -1, "Missing", "tester");
        AuditLog gain = inventory.manualAdjustment(p.id(), 1, "Found", "tester");

        assertTrue(ReportService.isShrinkage(loss));
        assertFalse(ReportService.isShrinkage(gain));
    }

    @Test
    void auditHistoryCanBeFilteredByProductAndAction() {
        Product a = newProduct("H1", "1.00", 10, 2);
        Product b = newProduct("H2", "1.00", 10, 2);
        inventory.restock(a.id(), 5, "Delivery", "tester");
        inventory.restock(b.id(), 7, "Delivery", "tester");
        inventory.recordDamagedOrExpired(a.id(), 1, "Broken", "tester");

        assertEquals(3, reports.auditHistory(a.id(), null).size());
        assertEquals(1, reports.auditHistory(a.id(), AuditActionType.DAMAGED_EXPIRED).size());
        assertEquals(4, reports.auditHistory(null, AuditActionType.RESTOCK).size()); // 2 initial + 2 restocks
    }

    @Test
    void emptySalesSummaryIsAllZeroWithScaleTwo() {
        ReportService.SalesSummary s = reports.salesSummary();

        assertEquals(0, s.totalTransactions());
        assertEquals(0, s.totalUnitsSold());
        assertEquals(new BigDecimal("0.00"), s.grossRevenue());
        assertEquals(new BigDecimal("0.00"), s.netRevenue());
    }
}
