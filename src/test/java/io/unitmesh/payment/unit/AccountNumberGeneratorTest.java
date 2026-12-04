package io.unitmesh.payment.unit;

import io.unitmesh.payment.account.AccountNumberGenerator;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AccountNumberGeneratorTest {

    private final AccountNumberGenerator generator = new AccountNumberGenerator();

    @Test
    void generatedAccountNumbersMatchFormatAndPassLuhn() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String accNum = generator.generate();
            assertThat(accNum).matches("UM\\d{10}");
            assertThat(AccountNumberGenerator.isValid(accNum)).isTrue();
            seen.add(accNum);
        }
        assertThat(seen.size()).isGreaterThan(190);
    }

    @Test
    void corruptedCheckDigitFailsLuhnValidation() {
        String valid = generator.generate();
        int lastDigit = valid.charAt(valid.length() - 1) - '0';
        int wrongDigit = (lastDigit + 1) % 10;
        String corrupted = valid.substring(0, valid.length() - 1) + wrongDigit;

        assertThat(AccountNumberGenerator.isValid(corrupted)).isFalse();
        assertThat(AccountNumberGenerator.isValid("XX1234567890")).isFalse();
        assertThat(AccountNumberGenerator.isValid("UM12345")).isFalse();
        assertThat(AccountNumberGenerator.isValid(null)).isFalse();
    }
}
