package com.inventory.ui;

import com.inventory.exception.DataAccessException;
import com.inventory.exception.InsufficientPaymentException;
import com.inventory.exception.InsufficientStockException;
import com.inventory.exception.InvalidInputException;
import com.inventory.exception.ProductNotFoundException;
import com.inventory.model.AuditActionType;
import com.inventory.model.AuditLog;
import com.inventory.model.CartItem;
import com.inventory.model.Product;
import com.inventory.model.Transaction;
import com.inventory.model.TransactionItem;
import com.inventory.repository.AuditLogRepository;
import com.inventory.repository.ProductRepository;
import com.inventory.repository.SqliteAuditLogRepository;
import com.inventory.repository.SqliteProductRepository;
import com.inventory.repository.SqliteTransactionRepository;
import com.inventory.repository.TransactionRepository;
import com.inventory.service.InventoryService;
import com.inventory.service.ReportService;
import com.inventory.service.TransactionService;
import com.inventory.util.DatabaseManager;
import com.inventory.util.InputValidator;
import com.inventory.util.MoneyUtil;

import java.io.InputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Scanner;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Menu-driven console front end. Run with --seed to load demo data. */
public class ConsoleApp {

    private static final BigDecimal DEFAULT_TAX_PERCENT = new BigDecimal("8.00");
    private static final DateTimeFormatter TS_FULL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter TS_SHORT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Pattern NUMERIC = Pattern.compile("[-+]?[0-9][0-9.,]*%?");
    private static final int RECEIPT_WIDTH = 44;

    private static final class EndOfInput extends RuntimeException {
    }

    private final InventoryService inventory;
    private final TransactionService transactions;
    private final ReportService reports;
    private final Scanner in;
    private final PrintStream out;
    private String operator = "unknown";

    public ConsoleApp(InventoryService inventory, TransactionService transactions, ReportService reports,
                      InputStream input, PrintStream out) {
        this.inventory = inventory;
        this.transactions = transactions;
        this.reports = reports;
        this.in = new Scanner(input);
        this.out = out;
    }

    public static void main(String[] args) {
        boolean seed = Arrays.asList(args).contains("--seed");
        DatabaseManager db = new DatabaseManager("jdbc:sqlite:" + System.getProperty("inventory.db", "inventory.db"));
        ProductRepository productRepo = new SqliteProductRepository();
        AuditLogRepository auditRepo = new SqliteAuditLogRepository();
        TransactionRepository txnRepo = new SqliteTransactionRepository();
        InventoryService inventoryService = new InventoryService(db, productRepo, auditRepo);
        TransactionService transactionService = new TransactionService(db, productRepo, txnRepo, inventoryService);
        ReportService reportService = new ReportService(db, productRepo, auditRepo, txnRepo);
        new ConsoleApp(inventoryService, transactionService, reportService, System.in, System.out).run(seed);
    }

    public void run(boolean seedRequested) {
        try {
            out.println("==============================================");
            out.println("   INVENTORY & TRANSACTION AUDIT SYSTEM");
            out.println("==============================================");
            if (seedRequested) {
                safely(this::seedDemoData);
            } else if (inventory.countProducts() == 0
                    && askYesNo("The database is empty. Load sample demo data? (y/n): ")) {
                safely(this::seedDemoData);
            }
            operator = ask("Operator name: ", v -> InputValidator.requireNonBlank(v, "Operator name"));
            mainMenu();
        } catch (EndOfInput e) {
            out.println();
            out.println("Input closed. Goodbye.");
        }
    }

    // ------------------------------------------------------------------ menus

    private void mainMenu() {
        while (true) {
            out.println();
            out.println("--- MAIN MENU (operator: " + operator + ") ---");
            out.println("  1) Products");
            out.println("  2) Stock operations");
            out.println("  3) Checkout (new sale)");
            out.println("  4) Reports");
            out.println("  0) Exit");
            switch (readLine("Select option: ")) {
                case "1" -> productMenu();
                case "2" -> stockMenu();
                case "3" -> safely(this::checkoutFlow);
                case "4" -> reportMenu();
                case "0" -> {
                    out.println("Goodbye.");
                    return;
                }
                default -> out.println("  ! Invalid option. Please choose from the menu.");
            }
        }
    }

    private void productMenu() {
        while (true) {
            out.println();
            out.println("--- PRODUCTS ---");
            out.println("  1) Add product");
            out.println("  2) Update product");
            out.println("  3) List all products");
            out.println("  4) Search (ID, SKU or name)");
            out.println("  0) Back");
            switch (readLine("Select option: ")) {
                case "1" -> safely(this::addProduct);
                case "2" -> safely(this::updateProduct);
                case "3" -> safely(() -> printProducts(inventory.listProducts()));
                case "4" -> safely(this::searchProducts);
                case "0" -> {
                    return;
                }
                default -> out.println("  ! Invalid option.");
            }
        }
    }

    private void stockMenu() {
        while (true) {
            out.println();
            out.println("--- STOCK OPERATIONS ---");
            out.println("  1) Restock");
            out.println("  2) Record damaged / expired stock");
            out.println("  3) Record customer return");
            out.println("  4) Manual adjustment (+/-)");
            out.println("  5) Physical count reconciliation");
            out.println("  0) Back");
            switch (readLine("Select option: ")) {
                case "1" -> safely(this::restock);
                case "2" -> safely(this::damaged);
                case "3" -> safely(this::customerReturn);
                case "4" -> safely(this::manualAdjustment);
                case "5" -> safely(this::reconcile);
                case "0" -> {
                    return;
                }
                default -> out.println("  ! Invalid option.");
            }
        }
    }

    private void reportMenu() {
        while (true) {
            out.println();
            out.println("--- REPORTS ---");
            out.println("  1) Low-stock report");
            out.println("  2) Audit history (filter by product / action)");
            out.println("  3) Shrinkage report (stock losses)");
            out.println("  4) Sales & revenue summary");
            out.println("  0) Back");
            switch (readLine("Select option: ")) {
                case "1" -> safely(this::lowStockReport);
                case "2" -> safely(this::auditHistoryReport);
                case "3" -> safely(this::shrinkageReport);
                case "4" -> safely(this::salesReport);
                case "0" -> {
                    return;
                }
                default -> out.println("  ! Invalid option.");
            }
        }
    }

    // --------------------------------------------------------------- products

    private void addProduct() {
        String sku = ask("SKU: ", InputValidator::requireSku);
        String name = ask("Name: ", v -> InputValidator.requireNonBlank(v, "Name"));
        BigDecimal price = ask("Unit price: ", v -> InputValidator.parseMoney(v, "Unit price"));
        int stock = ask("Initial stock (0 if none): ", v -> InputValidator.parseNonNegativeInt(v, "Initial stock"));
        int reorder = ask("Reorder level: ", v -> InputValidator.parseNonNegativeInt(v, "Reorder level"));
        Product created = inventory.addProduct(sku, name, price, stock, reorder, operator);
        out.println("  OK: added " + created.sku() + " (id " + created.id() + ") with stock " + created.stockQty());
    }

    private void updateProduct() {
        Product current = askProduct();
        out.println("  Leave a field empty to keep its current value.");
        String name = askOptional("New name [" + current.name() + "]: ",
                v -> InputValidator.requireNonBlank(v, "Name")).orElse(current.name());
        BigDecimal price = askOptional("New unit price [" + MoneyUtil.format(current.unitPrice()) + "]: ",
                v -> InputValidator.parseMoney(v, "Unit price")).orElse(current.unitPrice());
        int reorder = askOptional("New reorder level [" + current.reorderLevel() + "]: ",
                v -> InputValidator.parseNonNegativeInt(v, "Reorder level")).orElse(current.reorderLevel());
        Product updated = inventory.updateProduct(current.id(), name, price, reorder);
        out.println("  OK: updated " + updated.sku());
        out.println("  (Stock quantity can only be changed through Stock operations so it is audited.)");
    }

    private void searchProducts() {
        String keyword = ask("Search (ID, SKU or name): ", v -> InputValidator.requireNonBlank(v, "Search term"));
        printProducts(inventory.searchProducts(keyword));
    }

    // ------------------------------------------------------------------ stock

    private void restock() {
        Product product = askProduct();
        int qty = ask("Quantity received: ", v -> InputValidator.parsePositiveInt(v, "Quantity"));
        String reason = askWithDefault("Reason [Restock]: ", "Restock");
        printStockResult(inventory.restock(product.id(), qty, reason, operator));
    }

    private void damaged() {
        Product product = askProduct();
        int qty = ask("Quantity damaged/expired: ", v -> InputValidator.parsePositiveInt(v, "Quantity"));
        String reason = askWithDefault("Reason [Damaged/expired]: ", "Damaged/expired");
        printStockResult(inventory.recordDamagedOrExpired(product.id(), qty, reason, operator));
    }

    private void customerReturn() {
        Product product = askProduct();
        int qty = ask("Quantity returned: ", v -> InputValidator.parsePositiveInt(v, "Quantity"));
        String reason = askWithDefault("Reason [Customer return]: ", "Customer return");
        printStockResult(inventory.recordReturn(product.id(), qty, reason, operator));
    }

    private void manualAdjustment() {
        Product product = askProduct();
        int delta = ask("Adjustment (e.g. 5 or -3): ", v -> InputValidator.parseNonZeroInt(v, "Adjustment"));
        String reason = ask("Reason (required): ", v -> InputValidator.requireNonBlank(v, "Reason"));
        printStockResult(inventory.manualAdjustment(product.id(), delta, reason, operator));
    }

    private void reconcile() {
        Product product = askProduct();
        out.println("  System quantity for " + product.sku() + ": " + product.stockQty());
        int counted = ask("Physical count: ", v -> InputValidator.parseNonNegativeInt(v, "Physical count"));
        Optional<AuditLog> result = inventory.reconcileStock(product.id(), counted, operator);
        if (result.isPresent()) {
            out.println("  Discrepancy found and logged.");
            printStockResult(result.get());
        } else {
            out.println("  OK: physical count matches the system. No adjustment needed.");
        }
    }

    private void printStockResult(AuditLog log) {
        out.printf("  OK: %s %s  %d -> %d (%+d)  [audit #%d]%n", log.actionType(), log.sku(),
                log.qtyBefore(), log.qtyAfter(), log.delta(), log.auditId());
    }

    // --------------------------------------------------------------- checkout

    private void checkoutFlow() {
        List<CartItem> cart = new ArrayList<>();
        while (true) {
            printCart(cart);
            out.println("  1) Add item   2) Remove item   3) Pay & finish   0) Cancel sale");
            switch (readLine("Select option: ")) {
                case "1" -> safely(() -> addToCart(cart));
                case "2" -> safely(() -> removeFromCart(cart));
                case "3" -> {
                    if (cart.isEmpty()) {
                        out.println("  ! The cart is empty.");
                    } else if (processPayment(cart)) {
                        return;
                    }
                }
                case "0" -> {
                    out.println("  Sale cancelled.");
                    return;
                }
                default -> out.println("  ! Invalid option.");
            }
        }
    }

    private void addToCart(List<CartItem> cart) {
        Product product = askProduct();
        int qty = ask("Quantity: ", v -> InputValidator.parsePositiveInt(v, "Quantity"));
        int alreadyInCart = cart.stream()
                .filter(i -> i.productId() == product.id())
                .mapToInt(CartItem::quantity).sum();
        if (alreadyInCart + qty > product.stockQty()) {
            throw new InsufficientStockException(product.sku(), alreadyInCart + qty, product.stockQty());
        }
        cart.removeIf(i -> i.productId() == product.id());
        cart.add(CartItem.of(product, alreadyInCart + qty));
        out.println("  OK: cart now has " + (alreadyInCart + qty) + " x " + product.name());
    }

    private void removeFromCart(List<CartItem> cart) {
        if (cart.isEmpty()) {
            throw new InvalidInputException("The cart is empty.");
        }
        int line = ask("Line number to remove: ", v -> InputValidator.parsePositiveInt(v, "Line number"));
        if (line > cart.size()) {
            throw new InvalidInputException("There is no line " + line + " in the cart.");
        }
        CartItem removed = cart.remove(line - 1);
        out.println("  OK: removed " + removed.name());
    }

    /** Returns true when the sale completed, false to go back to the cart menu. */
    private boolean processPayment(List<CartItem> cart) {
        BigDecimal taxPercent = askOptional(
                "Tax rate % [" + MoneyUtil.format(DEFAULT_TAX_PERCENT) + "]: ",
                v -> InputValidator.parsePercent(v, "Tax rate")).orElse(DEFAULT_TAX_PERCENT);
        BigDecimal taxRate = MoneyUtil.percentToRate(taxPercent);
        BigDecimal subtotal = cart.stream().map(CartItem::lineTotal).reduce(MoneyUtil.ZERO, BigDecimal::add);
        BigDecimal discount = askDiscount(subtotal);

        TransactionService.PriceBreakdown quote = TransactionService.calculate(subtotal, discount, taxRate);
        out.println();
        out.printf("  Subtotal : %10s%n", MoneyUtil.format(quote.subtotal()));
        out.printf("  Discount : %10s%n", "-" + MoneyUtil.format(quote.discountAmount()));
        out.printf("  Tax %5s%%: %10s%n", MoneyUtil.format(taxPercent), MoneyUtil.format(quote.taxAmount()));
        out.printf("  TOTAL DUE: %10s%n", MoneyUtil.format(quote.totalAmount()));

        while (true) {
            String entry = readLine("Amount paid (or 'c' to go back): ");
            if (entry.equalsIgnoreCase("c")) {
                return false;
            }
            BigDecimal paid;
            try {
                paid = InputValidator.parseMoney(entry, "Amount paid");
            } catch (InvalidInputException e) {
                out.println("  ! " + e.getMessage());
                continue;
            }
            try {
                Transaction receipt = transactions.checkout(cart, taxRate, discount, paid, operator);
                printReceipt(receipt);
                return true;
            } catch (InsufficientPaymentException e) {
                out.println("  ! " + e.getMessage());
            } catch (InsufficientStockException | ProductNotFoundException e) {
                out.println("  ! " + e.getMessage() + " Nothing was charged. Please adjust the cart.");
                return false;
            }
        }
    }

    private BigDecimal askDiscount(BigDecimal subtotal) {
        while (true) {
            BigDecimal discount = askOptional("Discount amount [0.00]: ",
                    v -> InputValidator.parseMoney(v, "Discount")).orElse(MoneyUtil.ZERO);
            if (discount.compareTo(subtotal) > 0) {
                out.println("  ! Discount cannot exceed the subtotal (" + MoneyUtil.format(subtotal) + ").");
            } else {
                return discount;
            }
        }
    }

    private void printCart(List<CartItem> cart) {
        out.println();
        out.println("--- CURRENT SALE ---");
        if (cart.isEmpty()) {
            out.println("  (cart is empty)");
            return;
        }
        List<String[]> rows = new ArrayList<>();
        BigDecimal subtotal = MoneyUtil.ZERO;
        for (int i = 0; i < cart.size(); i++) {
            CartItem item = cart.get(i);
            rows.add(new String[]{String.valueOf(i + 1), item.sku(), trunc(item.name(), 28),
                    String.valueOf(item.quantity()), MoneyUtil.format(item.unitPrice()),
                    MoneyUtil.format(item.lineTotal())});
            subtotal = subtotal.add(item.lineTotal());
        }
        printTable(new String[]{"#", "SKU", "Item", "Qty", "Price", "Line total"}, rows);
        out.println("  Subtotal: " + MoneyUtil.format(subtotal));
    }

    private void printReceipt(Transaction t) {
        String heavy = "=".repeat(RECEIPT_WIDTH);
        String light = "-".repeat(RECEIPT_WIDTH);
        out.println();
        out.println(heavy);
        out.println(center("SALE RECEIPT"));
        out.println(heavy);
        out.println("Receipt # : " + t.transactionId());
        out.println("Date      : " + t.timestamp().format(TS_FULL));
        out.println("Operator  : " + t.operatorName());
        out.println(light);
        out.println(String.format("%-20s %4s %8s %9s", "Item", "Qty", "Price", "Total"));
        out.println(light);
        for (TransactionItem item : t.items()) {
            out.println(String.format("%-20s %4d %8s %9s", trunc(item.name(), 20), item.quantity(),
                    MoneyUtil.format(item.unitPrice()), MoneyUtil.format(item.lineTotal())));
        }
        out.println(light);
        out.println(summaryLine("Subtotal", MoneyUtil.format(t.subtotal())));
        out.println(summaryLine("Discount", "-" + MoneyUtil.format(t.discountAmount())));
        out.println(summaryLine("Tax (" + MoneyUtil.format(MoneyUtil.rateToPercent(t.taxRate())) + "%)",
                MoneyUtil.format(t.taxAmount())));
        out.println(light);
        out.println(summaryLine("TOTAL", MoneyUtil.format(t.totalAmount())));
        out.println(summaryLine("Amount paid", MoneyUtil.format(t.amountPaid())));
        out.println(summaryLine("Change due", MoneyUtil.format(t.changeDue())));
        out.println(heavy);
        out.println(center("Thank you!"));
        out.println(heavy);
    }

    private String summaryLine(String label, String value) {
        return String.format("%-34s %9s", label, value);
    }

    private String center(String text) {
        int pad = Math.max(0, (RECEIPT_WIDTH - text.length()) / 2);
        return " ".repeat(pad) + text;
    }

    // ---------------------------------------------------------------- reports

    private void lowStockReport() {
        List<Product> low = reports.lowStockReport();
        out.println();
        out.println("--- LOW-STOCK REPORT (stock <= reorder level) ---");
        if (low.isEmpty()) {
            out.println("  All products are above their reorder level.");
        } else {
            printProducts(low);
        }
    }

    private void auditHistoryReport() {
        Optional<String> productRef = askOptional("Filter by product ID/SKU (blank = all): ",
                v -> InputValidator.requireNonBlank(v, "Product ID or SKU"));
        Long productId = productRef.isPresent() ? inventory.findByIdOrSku(productRef.get()).id() : null;
        AuditActionType type = askOptional("Filter by action " + Arrays.toString(AuditActionType.values())
                + " (blank = all): ", v -> InputValidator.parseEnum(AuditActionType.class, v, "Action type"))
                .orElse(null);
        List<AuditLog> logs = reports.auditHistory(productId, type);
        out.println();
        out.println("--- AUDIT HISTORY (" + logs.size() + " entries; LOSS = shrinkage) ---");
        printAuditTable(logs);
    }

    private void shrinkageReport() {
        Optional<String> productRef = askOptional("Filter by product ID/SKU (blank = all): ",
                v -> InputValidator.requireNonBlank(v, "Product ID or SKU"));
        Long productId = productRef.isPresent() ? inventory.findByIdOrSku(productRef.get()).id() : null;
        ReportService.ShrinkageReport report = reports.shrinkageReport(productId);
        out.println();
        out.println("--- SHRINKAGE REPORT (damaged/expired + negative manual adjustments) ---");
        printAuditTable(report.entries());
        out.println("  Units lost: " + report.totalUnitsLost());
        out.println("  Estimated loss value (at current prices): " + MoneyUtil.format(report.estimatedLossValue()));
    }

    private void salesReport() {
        ReportService.SalesSummary s = reports.salesSummary();
        out.println();
        out.println("--- SALES & REVENUE SUMMARY ---");
        out.printf("  Total transactions : %d%n", s.totalTransactions());
        out.printf("  Total units sold   : %d%n", s.totalUnitsSold());
        out.printf("  Gross revenue      : %12s%n", MoneyUtil.format(s.grossRevenue()));
        out.printf("  Tax collected      : %12s%n", MoneyUtil.format(s.taxCollected()));
        out.printf("  Discounts given    : %12s%n", MoneyUtil.format(s.discountsGiven()));
        out.printf("  Net revenue        : %12s%n", MoneyUtil.format(s.netRevenue()));
        out.println("  (Net revenue = gross revenue - tax collected)");
    }

    // --------------------------------------------------------------- printing

    private void printProducts(List<Product> list) {
        if (list.isEmpty()) {
            out.println("  No products found.");
            return;
        }
        List<String[]> rows = new ArrayList<>();
        for (Product p : list) {
            rows.add(new String[]{String.valueOf(p.id()), p.sku(), trunc(p.name(), 30),
                    MoneyUtil.format(p.unitPrice()), String.valueOf(p.stockQty()),
                    String.valueOf(p.reorderLevel()), p.isLowStock() ? "LOW" : "OK"});
        }
        printTable(new String[]{"ID", "SKU", "Name", "Price", "Stock", "Reorder", "Status"}, rows);
    }

    private void printAuditTable(List<AuditLog> logs) {
        if (logs.isEmpty()) {
            out.println("  No audit entries found.");
            return;
        }
        List<String[]> rows = new ArrayList<>();
        for (AuditLog l : logs) {
            rows.add(new String[]{String.valueOf(l.auditId()), l.timestamp().format(TS_SHORT), l.sku(),
                    l.actionType().name(), String.valueOf(l.qtyBefore()), String.valueOf(l.qtyAfter()),
                    String.format("%+d", l.delta()), trunc(l.operatorName(), 12), trunc(l.reason(), 40),
                    ReportService.isShrinkage(l) ? "LOSS" : ""});
        }
        printTable(new String[]{"ID", "Time", "SKU", "Action", "Before", "After", "Delta", "Operator",
                "Reason", "Flag"}, rows);
    }

    private void printTable(String[] headers, List<String[]> rows) {
        int[] widths = new int[headers.length];
        for (int i = 0; i < headers.length; i++) {
            widths[i] = headers[i].length();
        }
        for (String[] row : rows) {
            for (int i = 0; i < headers.length; i++) {
                widths[i] = Math.max(widths[i], row[i].length());
            }
        }
        StringBuilder sep = new StringBuilder("+");
        for (int width : widths) {
            sep.append("-".repeat(width + 2)).append('+');
        }
        out.println(sep);
        out.println(formatRow(headers, widths, false));
        out.println(sep);
        for (String[] row : rows) {
            out.println(formatRow(row, widths, true));
        }
        out.println(sep);
    }

    private String formatRow(String[] cells, int[] widths, boolean alignNumbers) {
        StringBuilder sb = new StringBuilder("|");
        for (int i = 0; i < cells.length; i++) {
            boolean right = alignNumbers && NUMERIC.matcher(cells[i]).matches();
            String pattern = "%" + (right ? "" : "-") + widths[i] + "s";
            sb.append(' ').append(String.format(pattern, cells[i])).append(" |");
        }
        return sb.toString();
    }

    private String trunc(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 3) + "...";
    }

    // ------------------------------------------------------------ input utils

    private String readLine(String prompt) {
        out.print(prompt);
        out.flush();
        if (!in.hasNextLine()) {
            throw new EndOfInput();
        }
        return in.nextLine().trim();
    }

    /** Re-prompts until the parser accepts the input. */
    private <T> T ask(String prompt, Function<String, T> parser) {
        while (true) {
            String line = readLine(prompt);
            try {
                return parser.apply(line);
            } catch (InvalidInputException e) {
                out.println("  ! " + e.getMessage());
            }
        }
    }

    /** Blank input returns empty; anything else must parse. */
    private <T> Optional<T> askOptional(String prompt, Function<String, T> parser) {
        while (true) {
            String line = readLine(prompt);
            if (line.isEmpty()) {
                return Optional.empty();
            }
            try {
                return Optional.of(parser.apply(line));
            } catch (InvalidInputException e) {
                out.println("  ! " + e.getMessage());
            }
        }
    }

    private String askWithDefault(String prompt, String defaultValue) {
        String line = readLine(prompt);
        return line.isEmpty() ? defaultValue : InputValidator.requireNonBlank(line, "Reason");
    }

    private boolean askYesNo(String prompt) {
        while (true) {
            String line = readLine(prompt).toLowerCase();
            if (line.equals("y") || line.equals("yes")) {
                return true;
            }
            if (line.equals("n") || line.equals("no")) {
                return false;
            }
            out.println("  ! Please answer y or n.");
        }
    }

    private Product askProduct() {
        String ref = ask("Product ID or SKU: ", v -> InputValidator.requireNonBlank(v, "Product ID or SKU"));
        return inventory.findByIdOrSku(ref);
    }

    /** Runs one menu action; known application errors are shown, never thrown to the user. */
    private void safely(Runnable action) {
        try {
            action.run();
        } catch (EndOfInput e) {
            throw e;
        } catch (InvalidInputException | ProductNotFoundException | InsufficientStockException
                 | InsufficientPaymentException | DataAccessException e) {
            out.println("  ! " + e.getMessage());
        } catch (RuntimeException e) {
            out.println("  ! Unexpected error: " + e.getMessage());
        }
    }

    // -------------------------------------------------------------- demo data

    private void seedDemoData() {
        if (inventory.countProducts() > 0) {
            out.println("  Products already exist; skipping sample data.");
            return;
        }
        String op = "seed";
        Product beans = inventory.addProduct("COF-ESP", "Espresso Beans 1kg", new BigDecimal("18.50"), 40, 10, op);
        inventory.addProduct("TEA-GRN", "Green Tea Box", new BigDecimal("6.25"), 25, 8, op);
        inventory.addProduct("MUG-CER", "Ceramic Mug", new BigDecimal("9.99"), 15, 5, op);
        Product water = inventory.addProduct("WAT-500", "Bottled Water 500ml", new BigDecimal("1.20"), 120, 30, op);

        Product chocolate = inventory.addProduct("SNK-CHOC", "Chocolate Bar", new BigDecimal("2.75"), 12, 10, op);
        inventory.recordDamagedOrExpired(chocolate.id(), 3, "Expired - past best-before date", op);

        Product notebook = inventory.addProduct("STA-NOTE", "A5 Notebook", new BigDecimal("4.40"), 8, 5, op);
        inventory.reconcileStock(notebook.id(), 3, op);

        transactions.checkout(List.of(CartItem.of(beans, 2), CartItem.of(water, 3)),
                new BigDecimal("0.0800"), MoneyUtil.ZERO, new BigDecimal("50.00"), op);
        out.println("  OK: sample data loaded (6 products, audit entries and 1 sale).");
    }
}
