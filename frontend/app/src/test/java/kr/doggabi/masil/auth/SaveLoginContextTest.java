package kr.doggabi.masil.auth;
import org.junit.Test;
import static org.junit.Assert.*;
public class SaveLoginContextTest {
 @Test public void initialLoginPreservesContextButAccountSwitchDoesNot() {
  SaveLoginContext guest=new SaveLoginContext("story","session",null,100);
  assertTrue(guest.canResume("new-user",101));assertFalse(guest.canResume(null,101));
  SaveLoginContext owned=new SaveLoginContext("story","session","owner",100);
  assertTrue(owned.canResume("owner",101));assertFalse(owned.canResume("another",101));
 }
 @Test public void expiredOrInvalidClockCannotResume() {
  SaveLoginContext context=new SaveLoginContext("story","session",null,100);
  assertFalse(context.canResume("uid",100+30*60*1000));assertFalse(context.canResume("uid",99));
 }
}
