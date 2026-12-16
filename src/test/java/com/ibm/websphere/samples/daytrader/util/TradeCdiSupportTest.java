package com.ibm.websphere.samples.daytrader.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import javax.interceptor.InvocationContext;

import org.junit.jupiter.api.Test;

import com.ibm.websphere.samples.daytrader.impl.direct.TradeDirect;
import com.ibm.websphere.samples.daytrader.interfaces.RuntimeMode;

// Covers runtime-mode qualifier selection (util/TradeRunTimeModeLiteral.java vs @RuntimeMode on TradeDirect) and the pass-through trace interceptor (util/TraceInterceptor.java).
class TradeCdiSupportTest {

  @Test
  void literalMatchesTheDirectImplementationQualifier() {
    RuntimeMode onTradeDirect = TradeDirect.class.getAnnotation(RuntimeMode.class);

    assertEquals("Direct (JDBC)", new TradeRunTimeModeLiteral("Direct (JDBC)").value());
    assertEquals(new TradeRunTimeModeLiteral("Direct (JDBC)"), onTradeDirect);
    assertNotEquals(new TradeRunTimeModeLiteral("Full EJB3"), onTradeDirect);
  }

  @Test
  void traceInterceptorProceedsAndReturnsTheResult() throws Exception {
    Object result = new Object();
    Method method = TradeDirect.class.getMethod("getQuote", String.class);
    InvocationContext ctx = new InvocationContext() {
      private Object[] params = { "s:1" };
      private final Map<String, Object> data = new HashMap<>();

      @Override
      public Object getTarget() {
        return null;
      }

      @Override
      public Object getTimer() {
        return null;
      }

      @Override
      public Method getMethod() {
        return method;
      }

      @Override
      public Constructor<?> getConstructor() {
        return null;
      }

      @Override
      public Object[] getParameters() {
        return params;
      }

      @Override
      public void setParameters(Object[] params) {
        this.params = params;
      }

      @Override
      public Map<String, Object> getContextData() {
        return data;
      }

      @Override
      public Object proceed() {
        return result;
      }
    };

    assertSame(result, new TraceInterceptor().logMethodEntry(ctx));
  }
}
