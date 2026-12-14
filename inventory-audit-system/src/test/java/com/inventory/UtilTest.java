package com.inventory;

import com.inventory.exception.InvalidInputException;
import com.inventory.model.AuditActionType;
import com.inventory.util.InputValidator;
import com.inventory.util.MoneyUtil;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UtilTest {

    @Test
    void moneyParsingAcceptsValidAmounts() {
        assertEquals(new BigDecimal("12.00"), MoneyUtil.parse("12"));
        assertEquals(new BigDecimal("1234.50"), MoneyUtil.parse("1,234.5"));
    }

    @Test
    void moneyParsingRejectsGarbageAndTooManyDecimals() {
        assertThrows(InvalidInputException.class, () -> MoneyUtil.parse("abc"));
        assertThrows(InvalidInputException.class, () -> MoneyUtil.parse("1.234"));
        assertThrows(InvalidInputException.class, () -> MoneyUtil.parse("   "));
        assertThrows(InvalidInputException.class, () -> MoneyUtil.parse(null));
    }

    @Test
    void negativeMoneyIsRejectedByValidator() {
        assertThrows(InvalidInputException.class, () -> InputValidator.parseMoney("-1.00", "Price"));
    }

    @Test
    void integerParsingRejectsInvalidInput() {
        assertThrows(InvalidInputException.class, () -> InputValidator.parsePositiveInt("0", "Quantity"));
        assertThrows(InvalidInputException.class, () -> InputValidator.parsePositiveInt("x", "Quantity"));
        assertThrows(InvalidInputException.class, () -> InputValidator.parseNonNegativeInt("-3", "Stock"));
        assertThrows(InvalidInputException.class, () -> InputValidator.parseNonZeroInt("0", "Adjustment"));
        assertEquals(7, InputValidator.parsePositiveInt(" 7 ", "Quantity"));
    }

    @Test
    void blankTextAndBadSkusAreRejected() {
        assertThrows(InvalidInputException.class, () -> InputValidator.requireNonBlank("   ", "Name"));
        assertThrows(InvalidInputException.class, () -> InputValidator.requireSku("bad sku!"));
        assertEquals("ABC-1", InputValidator.requireSku(" abc-1 "));
    }

    @Test
    void percentAndEnumParsing() {
        assertEquals(new BigDecimal("8.50"), InputValidator.parsePercent("8.5", "Tax"));
        assertThrows(InvalidInputException.class, () -> InputValidator.parsePercent("101", "Tax"));
        assertEquals(new BigDecimal("0.0850"), MoneyUtil.percentToRate(new BigDecimal("8.50")));
        assertEquals(AuditActionType.DAMAGED_EXPIRED,
                InputValidator.parseEnum(AuditActionType.class, "damaged expired", "Action"));
        assertThrows(InvalidInputException.class,
                () -> InputValidator.parseEnum(AuditActionType.class, "nonsense", "Action"));
    }
}
