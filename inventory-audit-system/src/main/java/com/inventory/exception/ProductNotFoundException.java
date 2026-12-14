package com.inventory.exception;

public class ProductNotFoundException extends RuntimeException {
    public ProductNotFoundException(String reference) {
        super("Product not found: " + reference);
    }
}
