package kr.doggabi.masil.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NicknameRulesTest {

	@Test
	public void acceptsOneToTwelveCharactersAfterTrimming() {
		assertTrue(NicknameRules.isValid("마"));
		assertTrue(NicknameRules.isValid(" 가나다라마바사아자차카타 "));
		assertFalse(NicknameRules.isValid("가나다라마바사아자차카타파"));
		assertFalse(NicknameRules.isValid("   "));
		assertFalse(NicknameRules.isValid(null));
	}

	@Test
	public void truncatesLongNamesToTwelveCharacters() {
		assertEquals("아주아주긴구글계정이름입", NicknameRules.truncate("아주아주긴구글계정이름입니다"));
		assertEquals("짧은이름", NicknameRules.truncate(" 짧은이름 "));
	}
}
