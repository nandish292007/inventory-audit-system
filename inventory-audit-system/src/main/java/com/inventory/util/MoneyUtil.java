package com.inventory.util;

import com.inventory.exception.InvalidInputException;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Central place for all monetary rules: BigDecimal, scale 2, HALF_UP. */
public final class MoneyUtil {

    public static final int SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;
    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE, ROUNDING);
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999.99");

    private MoneyUtil() {
    }

    public static BigDecimal scale(BigDecimal value) {
        return value.setScale(SCALE, ROUNDING);
    }

    /** Parses user text such as "12", "12.5" or "1,234.50" into a scale-2 amount. */
    public static BigDecimal parse(String text) {
        if (text == null || text.isBlank()) {
            throw new InvalidInputException("Amount must not be empty.");
        }
        String cleaned = text.trim().replace(",", "");
        BigDecimal value;
        try {
            value = new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            throw new InvalidInputException("'" + text.trim() + "' is not a valid amount.");
        }
        if (value.stripTrailingZeros().scale() > SCALE) {
            throw new InvalidInputException("Amounts may have at most 2 decimal places.");
        }
        if (value.abs().compareTo(MAX_AMOUNT) > 0) {
            throw new InvalidInputException("Amount is too large.");
        }
        return scale(value);
    }

    /** Converts a percentage such as 8.5 into a rate such as 0.0850. */
    public static BigDecimal percentToRate(BigDecimal percent) {
        return percent.divide(BigDecimal.valueOf(100), 4, ROUNDING);
    }

    public static BigDecimal rateToPercent(BigDecimal rate) {
        return rate.movePointRight(2).setScale(SCALE, ROUNDING);
    }

    public static String format(BigDecimal value) {
        return scale(value).toPlainString();
    }
}
