package com.inventory.model;

import com.inventory.exception.InvalidInputException;
import com.inventory.util.MoneyUtil;

import java.math.BigDecimal;
import java.util.Objects;

public record CartItem(long productId, String sku, String name, BigDecimal unitPrice, int quantity) {

    public CartItem {
        Objects.requireNonNull(sku, "sku");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(unitPrice, "unitPrice");
        if (quantity <= 0) {
            throw new InvalidInputException("Quantity must be greater than zero.");
        }
        unitPrice = MoneyUtil.scale(unitPrice);
    }

    public static CartItem of(Product product, int quantity) {
        return new CartItem(product.id(), product.sku(), product.name(), product.unitPrice(), quantity);
    }

    public BigDecimal lineTotal() {
        return MoneyUtil.scale(unitPrice.multiply(BigDecimal.valueOf(quantity)));
    }
}
