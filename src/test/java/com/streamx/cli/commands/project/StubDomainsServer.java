package com.streamx.cli.commands.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Project domains with independent staged and published configurations. */
public class StubDomainsServer implements AutoCloseable {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final HttpServer server;
  private final List<String> requests = new ArrayList<>();
  private final List<String> requestBodies = new ArrayList<>();
  private final Deque<String> queuedLists = new ArrayDeque<>();
  private final Deque<String> queuedChecks = new ArrayDeque<>();
  private final Map<String, String> applied = new LinkedHashMap<>();

  private final Map<String, String> staged = new LinkedHashMap<>();
  private int forcedStatus;
  private int forcedAddStatus;
  private String forcedBody = "";
  private boolean setupAllowed = true;

  public StubDomainsServer() throws IOException {
    this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/api/v1/organizations", this::route);
    server.start();
  }

  public String getUrl() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  public List<String> getRequests() {
    return requests;
  }

  public List<String> getRequestBodies() {
    return requestBodies;
  }

  /** Domains the project has applied, as built by {@link #domain}. */
  public synchronized void applied(String... domains) {
    applied.clear();
    staged.clear();
    for (String domain : domains) {
      applied.put(field(domain, "domain"), domain);
      staged.put(field(domain, "id"), field(domain, "domain"));
    }
  }

  /** GET answers to give, in order, before answering with the applied domains again. */
  public synchronized void queueLists(String... lists) {
    queuedLists.addAll(List.of(lists));
  }

  /** DNS check answers to give, in order; the last one repeats. */
  public synchronized void queueChecks(String... checks) {
    queuedChecks.addAll(List.of(checks));
  }

  public synchronized void denyDomainSetup() {
    setupAllowed = false;
  }

  public synchronized void failWith(int status, String body) {
    this.forcedStatus = status;
    this.forcedBody = body;
  }

  public synchronized void failAddsWith(int status, String body) {
    this.forcedAddStatus = status;
    this.forcedBody = body;
  }

  /** A domain whose ID is the hostname's first label, as the platform derives it. */
  public static String domain(String host, String state, String reason, String lastCheckedAt) {
    return """
        {"id":"%s","domain":"%s","state":"%s",%s"attempts":2,%s"nextCheckAt":"2026-10-29T08:05:00Z",
         "dnsRecords":[
           {"type":"TXT","name":"_streamx-verification.%s",
            "value":"streamx-domain-verification=b3Jn"},
           {"type":"CNAME","name":"_acme-challenge.%s","value":"0a1b2c3d.acme.example.net"}]}
        """.formatted(host.substring(0, host.indexOf('.')), host, state,
        reason == null ? "" : "\"failureReason\":\"" + reason + "\",",
        lastCheckedAt == null ? "" : "\"lastCheckedAt\":\"" + lastCheckedAt + "\",",
        host, host);
  }

  /** A domain status with the TXT and certificate CNAME records in the given statuses. */
  public static String status(String host, String dnsChecks, String tlsCertificate, String txt,
      String certificate) {
    return """
        {"domain":"%1$s","checkedAt":"2026-10-29T09:00:00Z","dnsChecks":"%4$s",
         "tlsCertificate":"%5$s","records":[
          {"purpose":"OWNERSHIP_VERIFICATION","type":"TXT","name":"_streamx-verification.%1$s",
           "expected":["streamx-domain-verification=b3Jn"],"status":"%2$s","found":[]},
          {"purpose":"ACME_DELEGATION","type":"CNAME","name":"_acme-challenge.%1$s",
           "expected":["0a1b2c3d.acme.example.net"],"status":"%3$s","found":%6$s}]}
        """.formatted(host, txt, certificate, dnsChecks, tlsCertificate,
        "DNS_RECORD_VALUE_MISMATCH".equals(certificate) ? "[\"old.acme.example.org\"]" : "[]");
  }

  public static String list(String... domains) {
    return "{\"domains\":[" + String.join(",", domains) + "]}";
  }

  private synchronized void route(HttpExchange exchange) throws IOException {
    String method = exchange.getRequestMethod();
    String path = exchange.getRequestURI().getPath();
    String body = new String(readBody(exchange), StandardCharsets.UTF_8);
    boolean setupEndpoint = path.endsWith("/dns-records") || path.endsWith("/status")
        || path.endsWith("/verify") || path.endsWith("/domains") && !"GET".equals(method)
        || "DELETE".equals(method) && path.contains("/domains/");
    if ("true".equalsIgnoreCase(exchange.getRequestHeaders().getFirst("X-Permission-Check"))) {
      respond(exchange, setupEndpoint && !setupAllowed ? 404 : 204, "");
      return;
    }
    requests.add(method + " " + path);
    requestBodies.add(body);

    if (forcedStatus != 0) {
      respond(exchange, forcedStatus, forcedBody);
    } else if (setupEndpoint && !setupAllowed) {
      respond(exchange, 404, "");
    } else if (path.endsWith("/dns-records")) {
      String host = path.replaceAll(".*/domains/", "").replace("/dns-records", "");
      String domain = applied.get(host);
      if (domain == null) {
        respond(exchange, 404, "");
      } else {
        ObjectNode entry = (ObjectNode) MAPPER.readTree(domain);
        respond(exchange, 200, entry.retain("id", "domain", "dnsRecords").toString());
      }
    } else if (path.endsWith("/status")) {
      String answer = queuedChecks.size() > 1 ? queuedChecks.poll() : queuedChecks.peek();
      respond(exchange, 200, answer == null ? "" : answer);
    } else if ("POST".equals(method) && path.endsWith("/verify")) {
      String host = path.replaceAll(".*/domains/", "").replace("/verify", "");
      respond(exchange, 200, domain(host, "PENDING", null, null));
    } else if (path.endsWith("/config/changes/apply")) {
      Map<String, String> published = new LinkedHashMap<>();
      for (Map.Entry<String, String> entry : staged.entrySet()) {
        String host = entry.getValue();
        if (published.containsKey(host)) {
          respond(exchange, 400, MAPPER.writeValueAsString(Map.of(
              "errorMessage", "Validation failed", "violations", List.of(Map.of(
                  "field", "/domains/" + entry.getKey(), "message", "Duplicate domain")))));
          return;
        }
        published.put(host, withId(applied.getOrDefault(host, domain(host, "PENDING", null, null)),
            entry.getKey()));
      }
      applied.clear();
      applied.putAll(published);
      respond(exchange, 200, "{}");
    } else if (path.endsWith("/config/changes")) {
      Map<String, String> published = new LinkedHashMap<>();
      applied.values().forEach(value -> published.put(field(value, "id"), field(value, "domain")));
      if ("DELETE".equals(method)) {
        staged.clear();
        staged.putAll(published);
        respond(exchange, 204, "");
      } else {
        Map<String, Object> diff = Map.of("present", !published.equals(staged),
            "staged", Map.of("domains", staged), "differences", List.of());
        respond(exchange, 200, MAPPER.writeValueAsString(diff));
      }
    } else if (path.endsWith("/config/changes/filter")) {
      respond(exchange, 200,
          MAPPER.writeValueAsString(Map.of("staged", Map.of("domains", staged))));
    } else if ("POST".equals(method) && path.endsWith("/domains")) {
      if (forcedAddStatus != 0) {
        respond(exchange, forcedAddStatus, forcedBody);
        return;
      }
      String id = field(body, "id");
      String host = field(body, "domain");
      staged.put(id, host);
      respond(exchange, 200, withId(domain(host, "PENDING", null, null), id));
    } else if ("DELETE".equals(method)) {
      staged.remove(path.substring(path.lastIndexOf('/') + 1));
      respond(exchange, 204, "");
    } else {
      String answer = queuedLists.isEmpty()
          ? list(applied.values().toArray(String[]::new)) : queuedLists.poll();
      JsonNode domainList = MAPPER.readTree(answer);
      for (JsonNode entry : domainList.path("domains")) {
        ((ObjectNode) entry).remove("dnsRecords");
      }
      respond(exchange, 200, MAPPER.writeValueAsString(domainList));
    }
  }

  private static String withId(String json, String id) throws IOException {
    ObjectNode domain = (ObjectNode) MAPPER.readTree(json);
    domain.put("id", id);
    return MAPPER.writeValueAsString(domain);
  }

  private static String field(String json, String name) {
    try {
      return MAPPER.readTree(json).path(name).asText();
    } catch (IOException e) {
      throw new IllegalArgumentException(json, e);
    }
  }

  private static byte[] readBody(HttpExchange exchange) throws IOException {
    try (InputStream in = exchange.getRequestBody()) {
      return in.readAllBytes();
    }
  }

  private static void respond(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    if (bytes.length == 0) {
      exchange.sendResponseHeaders(status, -1);
    } else {
      exchange.sendResponseHeaders(status, bytes.length);
      exchange.getResponseBody().write(bytes);
    }
    exchange.close();
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
