# Inventory & Transaction Audit System

A business-agnostic inventory, checkout and audit console app (Java 17, SQLite, Maven).

## Requirements
- JDK 17 or newer
- Maven 3.8 or newer
- Internet access on the first build (Maven downloads sqlite-jdbc and JUnit)

## Quick start

| Goal | macOS / Linux | Windows |
|------|---------------|---------|
| Run with demo data | `./run.sh --seed` | `run.bat --seed` |
| Run (empty DB offers demo data) | `./run.sh` | `run.bat` |
| Run the JUnit tests | `./run.sh test` | `run.bat test` |
| Build a standalone jar | `./run.sh package` | `run.bat package` |

On macOS/Linux you may need `chmod +x run.sh` once.

Standalone jar after packaging:

    java -jar target/inventory-audit-system-1.0.0.jar --seed

Use another database file:

    java -Dinventory.db=/path/to/shop.db -jar target/inventory-audit-system-1.0.0.jar

## Plain Maven commands

    mvn test
    mvn compile exec:java
    mvn compile exec:java -Dexec.args="--seed"
    mvn package

## Notes
- The SQLite file `inventory.db` is created in the folder you run from.
- Every stock change goes through `InventoryService` and writes an immutable audit row;
  SQLite triggers block updates and deletes on the audit table.
- Checkout is one database transaction: transaction rows, stock deduction and SALE audit
  entries commit together or roll back together.
- Money uses `BigDecimal` (scale 2, HALF_UP). Net revenue = gross revenue - tax collected.
