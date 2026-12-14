package com.inventory.model;

import com.inventory.util.MoneyUtil;

import java.math.BigDecimal;
import java.util.Objects;

public record Product(long id, String sku, String name, BigDecimal unitPrice, int stockQty, int reorderLevel) {

    public Product {
        Objects.requireNonNull(sku, "sku");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(unitPrice, "unitPrice");
        if (stockQty < 0) {
            throw new IllegalArgumentException("stockQty cannot be negative");
        }
        if (reorderLevel < 0) {
            throw new IllegalArgumentException("reorderLevel cannot be negative");
        }
        unitPrice = MoneyUtil.scale(unitPrice);
    }

    public boolean isLowStock() {
        return stockQty <= reorderLevel;
    }

    public Product withStockQty(int newStockQty) {
        return new Product(id, sku, name, unitPrice, newStockQty, reorderLevel);
    }
}
