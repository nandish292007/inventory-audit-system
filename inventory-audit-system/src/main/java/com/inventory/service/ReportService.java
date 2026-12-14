package com.inventory.service;

import com.inventory.model.AuditActionType;
import com.inventory.model.AuditLog;
import com.inventory.model.Product;
import com.inventory.model.Transaction;
import com.inventory.repository.AuditLogRepository;
import com.inventory.repository.ProductRepository;
import com.inventory.repository.TransactionRepository;
import com.inventory.util.DatabaseManager;
import com.inventory.util.MoneyUtil;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class ReportService {

    /** Stock losses plus their estimated value at the products' current prices. */
    public record ShrinkageReport(List<AuditLog> entries, int totalUnitsLost, BigDecimal estimatedLossValue) {
    }

    /** netRevenue = grossRevenue - taxCollected (discounts are already reflected in gross revenue). */
    public record SalesSummary(int totalTransactions,
                               int totalUnitsSold,
                               BigDecimal grossRevenue,
                               BigDecimal taxCollected,
                               BigDecimal discountsGiven,
                               BigDecimal netRevenue) {
    }

    private final DatabaseManager db;
    private final ProductRepository products;
    private final AuditLogRepository audits;
    private final TransactionRepository transactions;

    public ReportService(DatabaseManager db, ProductRepository products,
                         AuditLogRepository audits, TransactionRepository transactions) {
        this.db = db;
        this.products = products;
        this.audits = audits;
        this.transactions = transactions;
    }

    /** Products where stockQty <= reorderLevel. */
    public List<Product> lowStockReport() {
        return db.executeRead(products::findLowStock);
    }

    /** Full audit history; both filters are optional. */
    public List<AuditLog> auditHistory(Long productId, AuditActionType actionType) {
        return db.executeRead(c -> audits.find(c, productId, actionType));
    }

    /** A loss is any DAMAGED_EXPIRED entry or a negative MANUAL_ADJUSTMENT. */
    public static boolean isShrinkage(AuditLog log) {
        return log.actionType() == AuditActionType.DAMAGED_EXPIRED
                || (log.actionType() == AuditActionType.MANUAL_ADJUSTMENT && log.delta() < 0);
    }

    public ShrinkageReport shrinkageReport(Long productId) {
        return db.executeRead(c -> {
            List<AuditLog> losses = audits.find(c, productId, null).stream()
                    .filter(ReportService::isShrinkage)
                    .toList();
            Map<Long, BigDecimal> prices = new HashMap<>();
            int units = 0;
            BigDecimal value = MoneyUtil.ZERO;
            for (AuditLog log : losses) {
                int lost = -log.delta();
                units += lost;
                BigDecimal price = prices.computeIfAbsent(log.productId(), id ->
                        products.findById(c, id).map(Product::unitPrice).orElse(MoneyUtil.ZERO));
                value = value.add(price.multiply(BigDecimal.valueOf(lost)));
            }
            return new ShrinkageReport(losses, units, MoneyUtil.scale(value));
        });
    }

    public SalesSummary salesSummary() {
        List<Transaction> all = db.executeRead(c -> transactions.findAll(c));
        int units = 0;
        BigDecimal gross = MoneyUtil.ZERO;
        BigDecimal tax = MoneyUtil.ZERO;
        BigDecimal discounts = MoneyUtil.ZERO;
        for (Transaction t : all) {
            units += t.totalUnits();
            gross = gross.add(t.totalAmount());
            tax = tax.add(t.taxAmount());
            discounts = discounts.add(t.discountAmount());
        }
        return new SalesSummary(all.size(), units, MoneyUtil.scale(gross), MoneyUtil.scale(tax),
                MoneyUtil.scale(discounts), MoneyUtil.scale(gross.subtract(tax)));
    }

    public Optional<Transaction> findTransaction(long transactionId) {
        return db.executeRead(c -> transactions.findById(c, transactionId));
    }
}
