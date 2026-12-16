package com.ibm.websphere.samples.daytrader.web.servlet;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import javax.enterprise.inject.Instance;
import javax.servlet.RequestDispatcher;
import javax.servlet.ServletConfig;
import javax.servlet.ServletContext;
import javax.servlet.ServletOutputStream;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.WriteListener;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import com.ibm.websphere.samples.daytrader.interfaces.TradeServices;

// Test support: map-backed servlet request/session/context/response that records which pages were dispatched to.
final class FakeWeb {

  static final class Dispatch {
    final String path;
    final Object results;

    Dispatch(String path, Object results) {
      this.path = path;
      this.results = results;
    }
  }

  final Map<String, String> params = new HashMap<>();
  final Map<String, Object> attributes = new HashMap<>();
  final Map<String, Object> sessionAttributes = new HashMap<>();
  final List<Dispatch> dispatches = new ArrayList<>();
  final StringWriter writerBody = new StringWriter();
  final ByteArrayOutputStream streamBody = new ByteArrayOutputStream();
  Consumer<String> onDispatch = path -> { };
  boolean sessionInvalidated;
  boolean sessionRecreatedAfterInvalidate;
  Integer errorStatus;
  String errorMessage;

  final HttpServletRequest request = mock(HttpServletRequest.class);
  final HttpServletResponse response = mock(HttpServletResponse.class);
  final HttpSession session = mock(HttpSession.class);
  final ServletContext context = mock(ServletContext.class);
  final ServletConfig config = mock(ServletConfig.class);

  FakeWeb() throws Exception {
    when(request.getParameter(anyString())).thenAnswer(i -> params.get(i.<String>getArgument(0)));
    when(request.getAttribute(anyString())).thenAnswer(i -> attributes.get(i.<String>getArgument(0)));
    doAnswer(i -> attributes.put(i.getArgument(0), i.getArgument(1))).when(request).setAttribute(anyString(), any());
    when(request.getSession()).thenReturn(session);
    when(request.getSession(anyBoolean())).thenAnswer(i -> {
      if (sessionInvalidated && i.<Boolean>getArgument(0)) {
        sessionRecreatedAfterInvalidate = true;
      }
      return session;
    });

    when(session.getAttribute(anyString())).thenAnswer(i -> sessionAttributes.get(i.<String>getArgument(0)));
    doAnswer(i -> sessionAttributes.put(i.getArgument(0), i.getArgument(1))).when(session).setAttribute(anyString(), any());
    doAnswer(i -> {
      sessionInvalidated = true;
      sessionAttributes.clear();
      return null;
    }).when(session).invalidate();

    when(context.getRequestDispatcher(anyString())).thenAnswer(i -> dispatcher(i.getArgument(0)));
    when(config.getServletContext()).thenReturn(context);
    when(config.getInitParameterNames()).thenReturn(Collections.emptyEnumeration());

    when(response.getWriter()).thenReturn(new PrintWriter(writerBody, true));
    when(response.getOutputStream()).thenReturn(new ServletOutputStream() {
      @Override
      public void write(int b) {
        streamBody.write(b);
      }

      @Override
      public boolean isReady() {
        return true;
      }

      @Override
      public void setWriteListener(WriteListener listener) {
      }
    });
    doAnswer(i -> {
      errorStatus = i.getArgument(0);
      errorMessage = i.getArgument(1);
      return null;
    }).when(response).sendError(anyInt(), anyString());
  }

  private RequestDispatcher dispatcher(String path) {
    return new RequestDispatcher() {
      @Override
      public void forward(ServletRequest req, ServletResponse resp) {
        record(path);
      }

      @Override
      public void include(ServletRequest req, ServletResponse resp) {
        record(path);
      }
    };
  }

  private void record(String path) {
    dispatches.add(new Dispatch(path, attributes.get("results")));
    onDispatch.accept(path);
  }

  List<String> dispatchedPaths() {
    List<String> paths = new ArrayList<>();
    dispatches.forEach(d -> paths.add(d.path));
    return paths;
  }

  @SuppressWarnings("unchecked")
  static Instance<TradeServices> services(TradeServices trade) {
    Instance<TradeServices> instance = mock(Instance.class);
    when(instance.select(any(Annotation.class))).thenReturn(instance);
    when(instance.get()).thenReturn(trade);
    return instance;
  }
}
