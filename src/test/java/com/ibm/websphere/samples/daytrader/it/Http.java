package com.ibm.websphere.samples.daytrader.it;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

// Test support: minimal cookie-keeping HTTP client for the integration tests against the running DayTrader app (daytrader.baseUrl).
final class Http {

  static final String BASE_URL = System.getProperty("daytrader.baseUrl", "http://localhost:9080/daytrader");

  static final class Response {
    final int status;
    final String contentType;
    final String body;

    Response(int status, String contentType, String body) {
      this.status = status;
      this.contentType = contentType;
      this.body = body;
    }
  }

  String sessionCookie;

  Response get(String path) throws IOException {
    return send(open(path, "GET"));
  }

  Response postForm(String path, Map<String, String> form) throws IOException {
    StringBuilder body = new StringBuilder();
    for (Map.Entry<String, String> field : form.entrySet()) {
      if (body.length() > 0) {
        body.append('&');
      }
      body.append(URLEncoder.encode(field.getKey(), "UTF-8")).append('=').append(URLEncoder.encode(field.getValue(), "UTF-8"));
    }
    HttpURLConnection connection = open(path, "POST");
    connection.setDoOutput(true);
    connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
    try (OutputStream out = connection.getOutputStream()) {
      out.write(body.toString().getBytes(StandardCharsets.UTF_8));
    }
    return send(connection);
  }

  HttpURLConnection open(String path, String method) throws IOException {
    HttpURLConnection connection = (HttpURLConnection) new URL(BASE_URL + path).openConnection();
    connection.setRequestMethod(method);
    connection.setConnectTimeout(10_000);
    connection.setReadTimeout(30_000);
    connection.setInstanceFollowRedirects(false);
    if (sessionCookie != null) {
      connection.setRequestProperty("Cookie", sessionCookie);
    }
    return connection;
  }

  private Response send(HttpURLConnection connection) throws IOException {
    int status = connection.getResponseCode();
    List<String> cookies = connection.getHeaderFields().get("Set-Cookie");
    if (cookies != null) {
      for (String cookie : cookies) {
        if (cookie.startsWith("JSESSIONID=")) {
          sessionCookie = cookie.split(";", 2)[0];
        }
      }
    }
    InputStream in = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    if (in != null) {
      try (InputStream stream = in) {
        byte[] buffer = new byte[8192];
        for (int n; (n = stream.read(buffer)) != -1;) {
          bytes.write(buffer, 0, n);
        }
      }
    }
    return new Response(status, connection.getContentType(), new String(bytes.toByteArray(), StandardCharsets.UTF_8));
  }
}
