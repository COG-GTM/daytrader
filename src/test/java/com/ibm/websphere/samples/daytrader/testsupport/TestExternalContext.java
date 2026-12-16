package com.ibm.websphere.samples.daytrader.testsupport;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.Principal;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.faces.context.ExternalContext;

/**
 * The JSF ExternalContext a DayTrader user's request sees: one HTTP session per user, and web resources
 * served from src/main/webapp as the deployed WAR would.
 */
public class TestExternalContext extends ExternalContext {

  static final Path WEBAPP = Paths.get("src", "main", "webapp");

  public final ServletDoubles.Session session = new ServletDoubles.Session();
  public final ServletDoubles.Request request = new ServletDoubles.Request(session, "/tradehome.faces");
  private boolean sessionCreated;

  @Override
  public Object getSession(boolean create) {
    if (session.invalidated) {
      return null;
    }
    if (create) {
      sessionCreated = true;
    }
    return sessionCreated ? session.proxy : null;
  }

  @Override
  public Object getRequest() {
    return request.proxy;
  }

  @Override
  public InputStream getResourceAsStream(String path) {
    try {
      Path file = WEBAPP.resolve(path.startsWith("/") ? path.substring(1) : path);
      return Files.exists(file) ? Files.newInputStream(file) : null;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public URL getResource(String path) throws MalformedURLException {
    Path file = WEBAPP.resolve(path.startsWith("/") ? path.substring(1) : path);
    return Files.exists(file) ? file.toUri().toURL() : null;
  }

  @Override
  public Map<String, Object> getSessionMap() {
    return session.attributes;
  }

  @Override public void dispatch(String path) { throw new UnsupportedOperationException(); }
  @Override public String encodeActionURL(String url) { throw new UnsupportedOperationException(); }
  @Override public String encodeNamespace(String name) { throw new UnsupportedOperationException(); }
  @Override public String encodeResourceURL(String url) { throw new UnsupportedOperationException(); }
  @Override public String encodeWebsocketURL(String url) { throw new UnsupportedOperationException(); }
  @Override public Map<String, Object> getApplicationMap() { throw new UnsupportedOperationException(); }
  @Override public String getAuthType() { throw new UnsupportedOperationException(); }
  @Override public Object getContext() { throw new UnsupportedOperationException(); }
  @Override public String getInitParameter(String name) { throw new UnsupportedOperationException(); }
  @Override public Map<String, String> getInitParameterMap() { throw new UnsupportedOperationException(); }
  @Override public String getRemoteUser() { throw new UnsupportedOperationException(); }
  @Override public String getRequestContextPath() { return "/daytrader"; }
  @Override public Map<String, Object> getRequestCookieMap() { throw new UnsupportedOperationException(); }
  @Override public Map<String, String> getRequestHeaderMap() { throw new UnsupportedOperationException(); }
  @Override public Map<String, String[]> getRequestHeaderValuesMap() { throw new UnsupportedOperationException(); }
  @Override public Locale getRequestLocale() { return Locale.US; }
  @Override public Iterator<Locale> getRequestLocales() { throw new UnsupportedOperationException(); }
  @Override public Map<String, Object> getRequestMap() { throw new UnsupportedOperationException(); }
  @Override public Map<String, String> getRequestParameterMap() { throw new UnsupportedOperationException(); }
  @Override public Iterator<String> getRequestParameterNames() { throw new UnsupportedOperationException(); }
  @Override public Map<String, String[]> getRequestParameterValuesMap() { throw new UnsupportedOperationException(); }
  @Override public String getRequestPathInfo() { throw new UnsupportedOperationException(); }
  @Override public String getRequestServletPath() { return request.servletPath; }
  @Override public Set<String> getResourcePaths(String path) { throw new UnsupportedOperationException(); }
  @Override public Object getResponse() { throw new UnsupportedOperationException(); }
  @Override public Principal getUserPrincipal() { throw new UnsupportedOperationException(); }
  @Override public boolean isUserInRole(String role) { throw new UnsupportedOperationException(); }
  @Override public void log(String message) { System.out.println(message); }
  @Override public void log(String message, Throwable exception) { System.out.println(message); }
  @Override public void redirect(String url) { throw new UnsupportedOperationException(); }
}
