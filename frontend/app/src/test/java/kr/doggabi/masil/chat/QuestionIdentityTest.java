package kr.doggabi.masil.chat;
import org.junit.Test;
import static org.junit.Assert.*;
public class QuestionIdentityTest {
    @Test public void aSessionCannotChangeOwners() {
        QuestionIdentity identity = new QuestionIdentity();
        assertFalse(identity.bind(null)); assertFalse(identity.bind(" "));
        assertFalse(identity.hasOwner());
        assertTrue(identity.bind("first")); assertTrue(identity.bind("first"));
        assertFalse(identity.bind("second")); assertTrue(identity.bind("first"));
        assertTrue(new QuestionIdentity().bind("second"));
    }
}
