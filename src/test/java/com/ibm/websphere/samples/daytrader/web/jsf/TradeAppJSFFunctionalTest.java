package com.ibm.websphere.samples.daytrader.web.jsf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.entities.AccountProfileDataBean;
import com.ibm.websphere.samples.daytrader.testsupport.DayTraderTestRuntime;
import com.ibm.websphere.samples.daytrader.testsupport.FacesNavigation;
import com.ibm.websphere.samples.daytrader.testsupport.TestExternalContext;

// Covers TradeAppJSF ("tradeapp" on welcome/register/account.xhtml) against the Derby-backed TradeDirect: login, register, profile update, logout and their faces-config.xml navigation.
class TradeAppJSFFunctionalTest {

  private static DayTraderTestRuntime app;
  private final TestExternalContext browser = new TestExternalContext();

  @BeforeAll
  static void boot() {
    app = DayTraderTestRuntime.get();
  }

  private TradeAppJSF registrationForm(String userID, String password, String confirm) {
    TradeAppJSF form = app.jsfBean(TradeAppJSF.class, browser);
    form.setUserID(userID);
    form.setPassword(password);
    form.setCpassword(confirm);
    form.setFullname("Test Trader");
    form.setAddress("1 Test Street");
    form.setEmail("trader@example.com");
    form.setCcn("0000-0000-0000-0000");
    form.setMoney("25000");
    return form;
  }

  @Test
  void requestsTheTradeServicesImplementationForTheConfiguredRuntimeMode() {
    app.services.requestedModes.clear();
    app.jsfBean(TradeAppJSF.class, browser);
    assertEquals("Direct (JDBC)", app.services.requestedModes.get(0));
  }

  @Test
  void loginStartsATradingSessionAndLoadsTheProfile() throws Exception {
    int loginsBefore = ((Number) app.queryValue("select logincount from accountejb where profile_userid='uid:3'")).intValue();
    TradeAppJSF form = app.jsfBean(TradeAppJSF.class, browser);
    form.setUserID("uid:3");
    form.setPassword("xxx");

    String outcome = form.login();

    assertEquals("Ready to Trade", outcome);
    assertEquals("/tradehome.xhtml", FacesNavigation.RULES.get("/welcome.xhtml|" + outcome));
    assertEquals("uid:3", browser.session.attributes.get("uidBean"));
    assertNotNull(browser.session.attributes.get("sessionCreationDate"));
    AccountProfileDataBean profile = app.trade.getAccountProfileData("uid:3");
    assertEquals(profile.getFullName(), form.getFullname());
    assertEquals(profile.getAddress(), form.getAddress());
    assertEquals(profile.getEmail(), form.getEmail());
    assertEquals(profile.getCreditCard(), form.getCcn());
    assertEquals("Ready to Trade", form.getResults());
    assertEquals("", form.getResults(), "results are shown once");
    assertEquals(loginsBefore + 1, ((Number) app.queryValue("select logincount from accountejb where profile_userid='uid:3'")).intValue());
  }

  @Test
  void loginWithAWrongPasswordStaysOnWelcomeWithoutASession() {
    TradeAppJSF form = app.jsfBean(TradeAppJSF.class, browser);
    form.setUserID("uid:3");
    form.setPassword("wrong");

    assertEquals("welcome", form.login());
    assertEquals("Could not find account", form.getResults());
    assertNull(browser.getSession(false));
  }

  @Test
  void loginWithAnUnknownUserStaysOnWelcome() {
    TradeAppJSF form = app.jsfBean(TradeAppJSF.class, browser);
    form.setUserID("uid:999999");

    assertEquals("welcome", form.login());
    assertEquals("/welcome.xhtml", FacesNavigation.RULES.get("/welcome.xhtml|" + "welcome"));
    assertNull(browser.getSession(false));
  }

  @Test
  void registerCreatesTheAccountAndLogsTheUserIn() throws Exception {
    String userID = "ru:jsf" + System.nanoTime();
    TradeAppJSF form = registrationForm(userID, "secret1", "secret1");

    String outcome = form.register();

    assertEquals("Registration operation succeeded", outcome);
    assertEquals("/tradehome.xhtml", FacesNavigation.RULES.get("/register.xhtml|" + outcome));
    assertTrue(form.getResults().startsWith("Registration operation succeeded;  Account "));
    assertEquals(userID, browser.session.attributes.get("uidBean"));
    assertEquals(0, new BigDecimal("25000").compareTo(app.trade.getAccountData(userID).getBalance()));
    assertEquals("Test Trader", app.trade.getAccountProfileData(userID).getFullName());
  }

  @Test
  void registerRejectsMismatchedPasswords() throws Exception {
    String userID = "ru:jsf" + System.nanoTime();
    TradeAppJSF form = registrationForm(userID, "secret1", "secret2");

    String outcome = form.register();

    assertEquals("Registration operation failed", outcome);
    assertEquals("/register.xhtml", FacesNavigation.RULES.get("/register.xhtml|" + outcome));
    assertEquals("Registration operation failed, your passwords did not match", form.getResults());
    assertEquals(0, ((Number) app.queryValue("select count(*) from accountprofileejb where userid='" + userID + "'")).intValue());
  }

  @Test
  void registerRejectsAUserIdThatIsAlreadyTaken() {
    TradeAppJSF form = registrationForm("uid:0", "secret1", "secret1");

    assertEquals("Registration operation failed", form.register());
    assertEquals("Registration operation failed;", form.getResults());
  }

  @Test
  void updateProfileSavesChangesWhenPasswordsMatch() throws Exception {
    String userID = "ru:jsf" + System.nanoTime();
    registrationForm(userID, "secret1", "secret1").register();
    TradeAppJSF form = registrationForm(userID, "secret2", "secret2");
    form.setFullname("Renamed Trader");
    form.setAddress("2 Test Street");

    String outcome = form.updateProfile();

    assertEquals("Go to account", outcome);
    assertEquals("/account.xhtml", FacesNavigation.RULES.get("/account.xhtml|" + outcome));
    assertEquals("Account profile update successful", form.getResults());
    AccountProfileDataBean saved = app.trade.getAccountProfileData(userID);
    assertEquals("Renamed Trader", saved.getFullName());
    assertEquals("2 Test Street", saved.getAddress());
    assertEquals("secret2", saved.getPassword());
  }

  @Test
  void updateProfileKeepsTheOldProfileWhenPasswordsDoNotMatch() throws Exception {
    String userID = "ru:jsf" + System.nanoTime();
    registrationForm(userID, "secret1", "secret1").register();
    TradeAppJSF form = registrationForm(userID, "secret2", "different");
    form.setFullname("Should Not Save");

    assertEquals("Go to account", form.updateProfile());
    assertEquals("Update profile error: passwords do not match", form.getResults());
    assertEquals("Test Trader", app.trade.getAccountProfileData(userID).getFullName());
  }

  @Test
  void logoutEndsTheSessionAndCountsTheLogout() throws Exception {
    int logoutsBefore = ((Number) app.queryValue("select logoutcount from accountejb where profile_userid='uid:5'")).intValue();
    TradeAppJSF form = app.jsfBean(TradeAppJSF.class, browser);
    form.setUserID("uid:5");
    form.login();

    String outcome = form.logout();

    assertEquals("welcome", outcome);
    assertEquals("/welcome.xhtml", FacesNavigation.RULES.get("/account.xhtml|" + outcome));
    assertTrue(browser.session.invalidated);
    assertNull(browser.getSession(false));
    assertEquals(1, browser.request.logoutCalls);
    assertEquals(logoutsBefore + 1, ((Number) app.queryValue("select logoutcount from accountejb where profile_userid='uid:5'")).intValue());
  }
}
