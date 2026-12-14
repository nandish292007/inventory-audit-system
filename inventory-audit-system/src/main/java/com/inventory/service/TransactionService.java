package com.inventory.service;

import com.inventory.exception.InsufficientPaymentException;
import com.inventory.exception.InsufficientStockException;
import com.inventory.exception.InvalidInputException;
import com.inventory.exception.ProductNotFoundException;
import com.inventory.model.AuditActionType;
import com.inventory.model.CartItem;
import com.inventory.model.Product;
import com.inventory.model.Transaction;
import com.inventory.model.TransactionItem;
import com.inventory.repository.ProductRepository;
import com.inventory.repository.TransactionRepository;
import com.inventory.util.DatabaseManager;
import com.inventory.util.InputValidator;
import com.inventory.util.MoneyUtil;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class TransactionService {

    /** Result of pricing a cart. All values have scale 2 (the rate has scale 4). */
    public record PriceBreakdown(BigDecimal subtotal,
                                 BigDecimal discountAmount,
                                 BigDecimal taxableAmount,
                                 BigDecimal taxRate,
                                 BigDecimal taxAmount,
                                 BigDecimal totalAmount) {
    }

    private final DatabaseManager db;
    private final ProductRepository products;
    private final TransactionRepository transactions;
    private final InventoryService inventory;

    public TransactionService(DatabaseManager db, ProductRepository products,
                              TransactionRepository transactions, InventoryService inventory) {
        this.db = db;
        this.products = products;
        this.transactions = transactions;
        this.inventory = inventory;
    }

    /**
     * Pricing rules: taxable = subtotal - discount; tax = taxable * rate (HALF_UP, 2 dp);
     * total = taxable + tax. The discount is a flat amount applied before tax.
     */
    public static PriceBreakdown calculate(BigDecimal subtotal, BigDecimal discountAmount, BigDecimal taxRate) {
        BigDecimal sub = MoneyUtil.scale(subtotal);
        BigDecimal discount = MoneyUtil.scale(discountAmount);
        if (discount.signum() < 0) {
            throw new InvalidInputException("Discount cannot be negative.");
        }
        if (discount.compareTo(sub) > 0) {
            throw new InvalidInputException("Discount cannot exceed the subtotal.");
        }
        if (taxRate.signum() < 0 || taxRate.compareTo(BigDecimal.ONE) > 0) {
            throw new InvalidInputException("Tax rate must be between 0 and 1 (0%-100%).");
        }
        BigDecimal rate = taxRate.setScale(4, MoneyUtil.ROUNDING);
        BigDecimal taxable = sub.subtract(discount);
        BigDecimal tax = taxable.multiply(rate).setScale(MoneyUtil.SCALE, MoneyUtil.ROUNDING);
        BigDecimal total = taxable.add(tax);
        return new PriceBreakdown(sub, discount, taxable, rate, tax, total);
    }

    /**
     * Atomic checkout. Inside ONE database transaction: stock for every line is validated, the
     * payment is validated, the Transaction + items are saved, stock is deducted and one SALE
     * audit entry per item is written. Any failure rolls everything back.
     */
    public Transaction checkout(List<CartItem> cart, BigDecimal taxRate, BigDecimal discountAmount,
                                BigDecimal amountPaid, String operatorName) {
        if (cart == null || cart.isEmpty()) {
            throw new InvalidInputException("The cart is empty.");
        }
        if (taxRate == null || discountAmount == null || amountPaid == null) {
            throw new InvalidInputException("Tax rate, discount and amount paid are required.");
        }
        String operator = InputValidator.requireNonBlank(operatorName, "Operator name");
        BigDecimal paid = MoneyUtil.scale(amountPaid);

        // Merge duplicate lines so stock is validated against the combined quantity.
        Map<Long, Integer> requested = new LinkedHashMap<>();
        for (CartItem item : cart) {
            requested.merge(item.productId(), item.quantity(), Integer::sum);
        }

        return db.executeInTransaction(c -> {
            // 1. Validate availability of every line before touching anything.
            Map<Long, Product> loaded = new LinkedHashMap<>();
            for (Map.Entry<Long, Integer> entry : requested.entrySet()) {
                Product product = products.findById(c, entry.getKey())
                        .orElseThrow(() -> new ProductNotFoundException(String.valueOf(entry.getKey())));
                if (product.stockQty() < entry.getValue()) {
                    throw new InsufficientStockException(product.sku(), entry.getValue(), product.stockQty());
                }
                loaded.put(product.id(), product);
            }

            // 2. Price from the current database prices (never from a stale cart).
            List<TransactionItem> items = new ArrayList<>();
            BigDecimal subtotal = MoneyUtil.ZERO;
            for (Map.Entry<Long, Integer> entry : requested.entrySet()) {
                Product product = loaded.get(entry.getKey());
                BigDecimal line = MoneyUtil.scale(
                        product.unitPrice().multiply(BigDecimal.valueOf(entry.getValue())));
                items.add(new TransactionItem(0, product.id(), product.sku(), product.name(),
                        product.unitPrice(), entry.getValue(), line));
                subtotal = subtotal.add(line);
            }
            PriceBreakdown breakdown = calculate(subtotal, discountAmount, taxRate);

            // 3. Validate payment before anything is written.
            if (paid.compareTo(breakdown.totalAmount()) < 0) {
                throw new InsufficientPaymentException(breakdown.totalAmount(), paid);
            }
            BigDecimal change = paid.subtract(breakdown.totalAmount());

            // 4. Persist the transaction, deduct stock, write SALE audit entries.
            Transaction saved = transactions.save(c, new Transaction(0, LocalDateTime.now(), operator, items,
                    breakdown.subtotal(), breakdown.discountAmount(), breakdown.taxRate(),
                    breakdown.taxAmount(), breakdown.totalAmount(), paid, change));
            for (TransactionItem item : saved.items()) {
                inventory.applyStockChange(c, loaded.get(item.productId()), -item.quantity(),
                        AuditActionType.SALE, "Sale receipt #" + saved.transactionId(), operator);
            }
            return saved;
        });
    }
}
