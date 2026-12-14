package com.inventory.util;

import com.inventory.exception.InvalidInputException;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;

/** Pure validation/parsing helpers. Every failure is an InvalidInputException with a friendly message. */
public final class InputValidator {

    private static final int MAX_TEXT_LENGTH = 200;
    private static final Pattern SKU_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,31}");

    private InputValidator() {
    }

    public static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidInputException(field + " must not be empty.");
        }
        String trimmed = value.trim();
        if (trimmed.length() > MAX_TEXT_LENGTH) {
            throw new InvalidInputException(field + " must be at most " + MAX_TEXT_LENGTH + " characters.");
        }
        return trimmed;
    }

    /** Validates a SKU and normalises it to upper case. */
    public static String requireSku(String value) {
        String trimmed = requireNonBlank(value, "SKU");
        if (!SKU_PATTERN.matcher(trimmed).matches()) {
            throw new InvalidInputException(
                    "SKU may contain only letters, digits, '-' and '_' (max 32 characters).");
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    public static int parseInt(String value, String field) {
        String trimmed = requireNonBlank(value, field);
        try {
            return Integer.parseInt(trimmed);
        } catch (NumberFormatException e) {
            throw new InvalidInputException(field + " must be a whole number.");
        }
    }

    public static int parsePositiveInt(String value, String field) {
        int parsed = parseInt(value, field);
        if (parsed <= 0) {
            throw new InvalidInputException(field + " must be greater than zero.");
        }
        return parsed;
    }

    public static int parseNonNegativeInt(String value, String field) {
        int parsed = parseInt(value, field);
        if (parsed < 0) {
            throw new InvalidInputException(field + " cannot be negative.");
        }
        return parsed;
    }

    public static int parseNonZeroInt(String value, String field) {
        int parsed = parseInt(value, field);
        if (parsed == 0) {
            throw new InvalidInputException(field + " cannot be zero.");
        }
        return parsed;
    }

    /** Non-negative money amount with at most two decimals. */
    public static BigDecimal parseMoney(String value, String field) {
        requireNonBlank(value, field);
        BigDecimal amount = MoneyUtil.parse(value);
        if (amount.signum() < 0) {
            throw new InvalidInputException(field + " cannot be negative.");
        }
        return amount;
    }

    /** Percentage between 0 and 100 inclusive (returned as entered, e.g. 8.5). */
    public static BigDecimal parsePercent(String value, String field) {
        BigDecimal percent = parseMoney(value, field);
        if (percent.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new InvalidInputException(field + " cannot exceed 100%.");
        }
        return percent;
    }

    public static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field) {
        String normalised = requireNonBlank(value, field)
                .toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        try {
            return Enum.valueOf(type, normalised);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException(
                    field + " must be one of: " + Arrays.toString(type.getEnumConstants()));
        }
    }
}
