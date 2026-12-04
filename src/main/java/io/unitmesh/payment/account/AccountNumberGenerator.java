package io.unitmesh.payment.account;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * Generates non-sequential account numbers of format "UM" + 10 digits,
 * where the 10th digit is a Luhn mod-10 check digit over the preceding 9 digits.
 */
@Component
public class AccountNumberGenerator {

    private static final String PREFIX = "UM";
    private final SecureRandom random = new SecureRandom();

    public String generate() {
        StringBuilder body = new StringBuilder(9);
        for (int i = 0; i < 9; i++) {
            body.append(random.nextInt(10));
        }
        int checkDigit = computeLuhnCheckDigit(body.toString());
        return PREFIX + body + checkDigit;
    }

    public static int computeLuhnCheckDigit(String nineDigits) {
        if (nineDigits == null || !nineDigits.matches("\\d{9}")) {
            throw new IllegalArgumentException("Expected 9 digits for Luhn computation");
        }
        int sum = 0;
        // Double every second digit starting from the rightmost payload digit (index 8, 6, 4, 2, 0)
        for (int i = nineDigits.length() - 1; i >= 0; i--) {
            int digit = nineDigits.charAt(i) - '0';
            int posFromRight = nineDigits.length() - i; // 1 for rightmost payload digit
            if (posFromRight % 2 == 1) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
        }
        return (10 - (sum % 10)) % 10;
    }

    public static boolean isValid(String accountNumber) {
        if (accountNumber == null || !accountNumber.matches("UM\\d{10}")) {
            return false;
        }
        String digits = accountNumber.substring(2);
        int expected = computeLuhnCheckDigit(digits.substring(0, 9));
        int actual = digits.charAt(9) - '0';
        return expected == actual;
    }
}
