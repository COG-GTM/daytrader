package com.ibm.websphere.samples.daytrader.testsupport;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.servlet.FilterConfig;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

/** In-memory servlet objects (session, request, response) with the Servlet 4.0 semantics the DayTrader web tier relies on. */
public final class ServletDoubles {

  private ServletDoubles() {
  }

  /** A map-backed HttpSession; attribute access after invalidate() throws IllegalStateException as the Servlet spec requires. */
  public static final class Session {
    public final Map<String, Object> attributes = new ConcurrentHashMap<>();
    public volatile boolean invalidated;
    public final HttpSession proxy = (HttpSession) Proxy.newProxyInstance(HttpSession.class.getClassLoader(),
        new Class<?>[] { HttpSession.class }, (p, m, args) -> {
          switch (m.getName()) {
          case "getAttribute":
            checkValid();
            return attributes.get((String) args[0]);
          case "setAttribute":
            checkValid();
            if (args[1] == null) {
              attributes.remove((String) args[0]);
            } else {
              attributes.put((String) args[0], args[1]);
            }
            return null;
          case "removeAttribute":
            checkValid();
            attributes.remove((String) args[0]);
            return null;
          case "getAttributeNames":
            checkValid();
            return Collections.enumeration(new ArrayList<>(attributes.keySet()));
          case "invalidate":
            checkValid();
            invalidated = true;
            attributes.clear();
            return null;
          case "getId":
            return "test-session-" + System.identityHashCode(this);
          case "hashCode":
            return System.identityHashCode(p);
          case "equals":
            return p == args[0];
          case "toString":
            return "HttpSession" + attributes;
          default:
            throw new UnsupportedOperationException(m.getName());
          }
        });

    private void checkValid() {
      if (invalidated) {
        throw new IllegalStateException("session invalidated");
      }
    }
  }

  /** An HttpServletRequest for a given servlet path that records logout() calls. */
  public static final class Request {
    public final Session session;
    public final String servletPath;
    public int logoutCalls;
    public final HttpServletRequest proxy;

    public Request(Session session, String servletPath) {
      this.session = session;
      this.servletPath = servletPath;
      this.proxy = (HttpServletRequest) Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(),
          new Class<?>[] { HttpServletRequest.class }, (p, m, args) -> {
            switch (m.getName()) {
            case "getSession":
              return session.proxy;
            case "getServletPath":
              return servletPath;
            case "logout":
              logoutCalls++;
              return null;
            case "toString":
              return "HttpServletRequest[" + servletPath + "]";
            default:
              throw new UnsupportedOperationException(m.getName());
            }
          });
    }
  }

  /** An HttpServletResponse that records redirects. */
  public static final class Response {
    public final List<String> redirects = new ArrayList<>();
    public final HttpServletResponse proxy = (HttpServletResponse) Proxy.newProxyInstance(HttpServletResponse.class.getClassLoader(),
        new Class<?>[] { HttpServletResponse.class }, (p, m, args) -> {
          if (m.getName().equals("sendRedirect")) {
            redirects.add((String) args[0]);
            return null;
          }
          if (m.getName().equals("toString")) {
            return "HttpServletResponse" + redirects;
          }
          throw new UnsupportedOperationException(m.getName());
        });
  }

  public static FilterConfig filterConfig(String name) {
    return (FilterConfig) Proxy.newProxyInstance(FilterConfig.class.getClassLoader(), new Class<?>[] { FilterConfig.class },
        (p, m, args) -> {
          if (m.getName().equals("getFilterName")) {
            return name;
          }
          if (m.getName().equals("getInitParameterNames")) {
            return Collections.emptyEnumeration();
          }
          return null;
        });
  }
}
