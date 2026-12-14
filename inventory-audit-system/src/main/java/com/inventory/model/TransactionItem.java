package com.inventory.model;

import java.math.BigDecimal;

public record TransactionItem(long itemId,
                              long productId,
                              String sku,
                              String name,
                              BigDecimal unitPrice,
                              int quantity,
                              BigDecimal lineTotal) {
}
