package com.inventory.repository;

import com.inventory.model.Transaction;

import java.sql.Connection;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository {

    /** Saves the header and all items; returns the transaction with generated ids. */
    Transaction save(Connection connection, Transaction transaction);

    Optional<Transaction> findById(Connection connection, long transactionId);

    List<Transaction> findAll(Connection connection);
}
