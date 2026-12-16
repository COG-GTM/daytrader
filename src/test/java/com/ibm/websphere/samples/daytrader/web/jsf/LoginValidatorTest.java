package com.ibm.websphere.samples.daytrader.web.jsf;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import javax.faces.application.FacesMessage;
import javax.faces.validator.ValidatorException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

// Covers LoginValidator ("loginValidator" on welcome.xhtml): user IDs must have the form uid:#.
class LoginValidatorTest {

  private final LoginValidator validator = new LoginValidator();

  @ParameterizedTest
  @ValueSource(strings = { "uid:0", "uid:7", "uid:14999" })
  void acceptsUserIdsOfTheFormUidNumber(String userID) {
    assertDoesNotThrow(() -> validator.validate(null, null, userID));
  }

  @ParameterizedTest
  @ValueSource(strings = { "uid:", "uid:abc", "UID:1", "ru:1", "uid:1 ", "bob" })
  void rejectsAnythingElseWithAnErrorMessage(String userID) {
    ValidatorException e = assertThrows(ValidatorException.class, () -> validator.validate(null, null, userID));
    assertEquals(FacesMessage.SEVERITY_ERROR, e.getFacesMessage().getSeverity());
    assertEquals("Username validation failed. Please provide username in this format: uid:#", e.getFacesMessage().getSummary());
  }
}
