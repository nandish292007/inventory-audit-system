package com.inventory.exception;

import com.inventory.util.MoneyUtil;

import java.math.BigDecimal;

public class InsufficientPaymentException extends RuntimeException {

    private final BigDecimal required;
    private final BigDecimal paid;

    public InsufficientPaymentException(BigDecimal required, BigDecimal paid) {
        super("Insufficient payment: total due is " + MoneyUtil.format(required)
                + " but only " + MoneyUtil.format(paid) + " was paid (short by "
                + MoneyUtil.format(required.subtract(paid)) + ").");
        this.required = required;
        this.paid = paid;
    }

    public BigDecimal getRequired() {
        return required;
    }

    public BigDecimal getPaid() {
        return paid;
    }
}
