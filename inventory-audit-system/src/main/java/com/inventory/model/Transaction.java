package com.inventory.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record Transaction(long transactionId,
                          LocalDateTime timestamp,
                          String operatorName,
                          List<TransactionItem> items,
                          BigDecimal subtotal,
                          BigDecimal discountAmount,
                          BigDecimal taxRate,
                          BigDecimal taxAmount,
                          BigDecimal totalAmount,
                          BigDecimal amountPaid,
                          BigDecimal changeDue) {

    public Transaction {
        items = List.copyOf(items);
    }

    public int totalUnits() {
        return items.stream().mapToInt(TransactionItem::quantity).sum();
    }

    public Transaction withItems(List<TransactionItem> newItems) {
        return new Transaction(transactionId, timestamp, operatorName, newItems, subtotal, discountAmount,
                taxRate, taxAmount, totalAmount, amountPaid, changeDue);
    }
}
