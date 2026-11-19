package kr.doggabi.masil.auth;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PasswordRulesTest {
    @Test
    public void enforcesInclusiveLengthBoundaries() {
        assertFalse(PasswordRules.hasValidLength("x".repeat(14)));
        assertTrue(PasswordRules.hasValidLength("x".repeat(15)));
        assertTrue(PasswordRules.hasValidLength("x".repeat(64)));
        assertFalse(PasswordRules.hasValidLength("x".repeat(65)));
    }

    @Test
    public void acceptsPassphrasesWithoutRequiredCharacterClasses() {
        assertTrue(PasswordRules.isValid("river cloud meadow"));
        assertTrue(PasswordRules.isValid("은하수 아래 조용한 산책로에서"));
        assertTrue(PasswordRules.isValid(" river cloud meadow! "));
    }

    @Test
    public void countsSupplementaryCharactersAsOneCharacter() {
        String characters = new String(Character.toChars(0x1F315)).repeat(8);
        assertFalse(PasswordRules.hasValidLength(characters));
    }

    @Test
    public void rejectsKnownCommonValuesAndRepeatedCharacters() {
        assertFalse(PasswordRules.isValid(" PASSWORDPASSWORD "));
        assertFalse(PasswordRules.isValid("123456789012345"));
        assertFalse(PasswordRules.isValid("x".repeat(15)));
    }
}
