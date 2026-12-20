package com.cardpricer.util;

import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import java.math.BigDecimal;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class PosMoneyFieldTest {

    private static void onField(Consumer<PosMoneyField> body) throws Exception {
        SwingUtilities.invokeAndWait(() -> body.accept(new PosMoneyField()));
    }

    private static void type(PosMoneyField field, String keys) {
        for (char key : keys.toCharArray()) field.replaceSelection(String.valueOf(key));
    }

    private static void backspace(PosMoneyField field) {
        try {
            field.getDocument().remove(field.getDocument().getLength() - 1, 1);
        } catch (BadLocationException e) {
            throw new AssertionError(e);
        }
    }

    private static void shows(PosMoneyField field, String text) {
        assertEquals(text, field.getText());
        assertEquals(text.isEmpty() ? BigDecimal.ZERO : new BigDecimal(text.endsWith(".") ? text + "00" : text).setScale(2),
                field.getValue());
    }

    @Test
    void digitsShiftInAsCents() throws Exception {
        onField(field -> {
            shows(field, "");
            type(field, "5");
            shows(field, "0.05");
            type(field, "000");
            shows(field, "50.00");
        });
    }

    @Test
    void decimalPointTurnsTypedDigitsIntoDollarsAndLimitsCentsToTwo() throws Exception {
        onField(field -> {
            type(field, "5.");
            shows(field, "5.");
            type(field, "129");
            shows(field, "5.12");
            type(field, ".");
            shows(field, "5.12");
        });
        onField(field -> {
            type(field, ".5");
            shows(field, "0.5");
        });
    }

    @Test
    void wholeDollarDigitsStopAtEight() throws Exception {
        onField(field -> {
            type(field, "1234567899");
            shows(field, "123456.78");
        });
    }

    @Test
    void otherCharactersAreIgnored() throws Exception {
        onField(field -> {
            type(field, "$a1 -,2");
            shows(field, "0.12");
        });
    }

    @Test
    void backspaceRemovesTheLastDigitInCentsMode() throws Exception {
        onField(field -> {
            type(field, "123");
            backspace(field);
            shows(field, "0.12");
            backspace(field);
            backspace(field);
            shows(field, "");
        });
    }

    @Test
    void backspacingPastTheDecimalPointReturnsToCentsMode() throws Exception {
        onField(field -> {
            type(field, "12.34");
            backspace(field);
            shows(field, "12.3");
            backspace(field);
            shows(field, "12.");
            backspace(field);
            shows(field, "0.12");
            type(field, "3");
            shows(field, "1.23");
        });
    }

    @Test
    void typingOverAFullSelectionStartsAgain() throws Exception {
        onField(field -> {
            field.setValue(new BigDecimal("12.50"));
            field.selectAll();
            type(field, "7");
            shows(field, "0.07");
        });
    }

    @Test
    void removingTheWholeTextClearsTheField() throws Exception {
        onField(field -> {
            type(field, "1.5");
            try {
                field.getDocument().remove(0, field.getDocument().getLength());
            } catch (BadLocationException e) {
                throw new AssertionError(e);
            }
            shows(field, "");
            type(field, "9");
            shows(field, "0.09");
        });
    }

    @Test
    void setTextIsReadAsTypedInput() throws Exception {
        onField(field -> {
            field.setText("$12.50");
            shows(field, "12.50");
            field.setText("5");
            shows(field, "0.05");
        });
    }

    @Test
    void insertStringIsReadAsTypedInput() throws Exception {
        onField(field -> {
            try {
                field.getDocument().insertString(0, "1.25", null);
            } catch (BadLocationException e) {
                throw new AssertionError(e);
            }
            shows(field, "1.25");
        });
    }

    @Test
    void setValueShowsTwoRoundedDecimalsAndStaysEditable() throws Exception {
        onField(field -> {
            field.setValue(new BigDecimal("3.455"));
            shows(field, "3.46");
            type(field, "9");
            shows(field, "3.46");
            backspace(field);
            type(field, "1");
            shows(field, "3.41");
        });
    }

    @Test
    void setValueOfZeroOrNothingEmptiesTheField() throws Exception {
        onField(field -> {
            for (BigDecimal empty : new BigDecimal[]{null, BigDecimal.ZERO, new BigDecimal("0.00")}) {
                field.setValue(new BigDecimal("4.00"));
                field.setValue(empty);
                shows(field, "");
            }
            type(field, "2");
            shows(field, "0.02");
        });
    }
}
