package com.ibm.websphere.samples.daytrader.impl.direct;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.entities.AccountDataBean;
import com.ibm.websphere.samples.daytrader.entities.AccountProfileDataBean;

// Covers TradeServices register/login/logout/profile behavior as implemented by TradeDirect (impl/direct/TradeDirect.java, interfaces/TradeServices.java).
class TradeDirectAccountTest {

  private static TradeHarness harness;
  private static int seq;

  @BeforeAll
  static void createDatabase() throws Exception {
    harness = TradeHarness.onFreshDatabase("accounts");
  }

  private static String register(String password) throws Exception {
    String userID = "uid:a" + (++seq);
    AccountDataBean account = harness.trade.register(userID, password, "Ada Account", "2 Ledger Way", userID + "@example.com",
        "1111-2222-3333-4444", new BigDecimal("2500.00"));
    assertNotNull(account);
    return userID;
  }

  @Test
  void registerCreatesAccountWithOpeningBalanceAndProfile() throws Exception {
    String userID = register("secret");

    AccountDataBean account = harness.trade.getAccountData(userID);
    assertEquals(userID, account.getProfileID());
    assertEquals(0, new BigDecimal("2500.00").compareTo(account.getBalance()));
    assertEquals(0, new BigDecimal("2500.00").compareTo(account.getOpenBalance()));
    assertEquals(0, account.getLoginCount());
    assertEquals(0, account.getLogoutCount());
    assertNotNull(account.getCreationDate());
    assertEquals(account.getAccountID(), harness.trade.getAccountData(account.getAccountID().intValue()).getAccountID());

    AccountProfileDataBean profile = harness.trade.getAccountProfileData(userID);
    assertEquals("secret", profile.getPassword());
    assertEquals("Ada Account", profile.getFullName());
    assertEquals("2 Ledger Way", profile.getAddress());
    assertEquals(userID + "@example.com", profile.getEmail());
    assertEquals("1111-2222-3333-4444", profile.getCreditCard());
  }

  @Test
  void loginWithCorrectPasswordRecordsTheLogin() throws Exception {
    String userID = register("pw1");

    AccountDataBean account = harness.trade.login(userID, "pw1");

    assertNotNull(account);
    assertEquals(1, account.getLoginCount());
    assertNotNull(account.getLastLogin());
    assertEquals(1, harness.trade.getAccountData(userID).getLoginCount());
  }

  @Test
  void loginWithWrongPasswordIsRejectedAndNotCounted() throws Exception {
    String userID = register("right");

    assertNull(harness.trade.login(userID, "wrong"));
    assertEquals(0, harness.trade.getAccountData(userID).getLoginCount());
  }

  @Test
  void loginForUnknownUserIsRejected() throws Exception {
    assertNull(harness.trade.login("uid:nobody", "pw"));
  }

  @Test
  void logoutIncrementsLogoutCount() throws Exception {
    String userID = register("pw");
    harness.trade.login(userID, "pw");

    harness.trade.logout(userID);
    harness.trade.logout(userID);

    assertEquals(2, harness.trade.getAccountData(userID).getLogoutCount());
  }

  @Test
  void updateAccountProfileReplacesEditableFields() throws Exception {
    String userID = register("old");
    AccountProfileDataBean changes = new AccountProfileDataBean(userID, "new", "Ada Updated", "3 New Rd", "new@example.com",
        "5555-6666-7777-8888");

    AccountProfileDataBean updated = harness.trade.updateAccountProfile(changes);

    assertEquals("Ada Updated", updated.getFullName());
    AccountProfileDataBean stored = harness.trade.getAccountProfileData(userID);
    assertEquals("new", stored.getPassword());
    assertEquals("3 New Rd", stored.getAddress());
    assertEquals("new@example.com", stored.getEmail());
    assertEquals("5555-6666-7777-8888", stored.getCreditCard());
    assertNotNull(harness.trade.login(userID, "new"));
  }

  @Test
  void lookupsForUnknownUserReturnNothing() throws Exception {
    assertNull(harness.trade.getAccountProfileData("uid:ghost"));
    assertNull(harness.trade.getAccountData("uid:ghost"));
    assertTrue(harness.trade.getHoldings("uid:ghost").isEmpty());
    assertTrue(harness.trade.getOrders("uid:ghost").isEmpty());
  }
}
