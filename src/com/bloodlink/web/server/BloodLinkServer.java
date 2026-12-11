package com.bloodlink.web.server;

import com.bloodlink.web.model.Donor;
import com.bloodlink.web.store.DonorStore;
import com.bloodlink.web.util.BloodCompatibility;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Embedded HTTP server serving the BloodLink REST API and static frontend assets.
 */
public class BloodLinkServer {
    public static final String SESSION_COOKIE = "bloodlink_sid";
    private static final long SESSION_MAX_AGE_SECONDS = 7 * 24 * 60 * 60;

    private final DonorStore store;
    private final Path frontendDir;
    private final HttpServer server;
    private final ExecutorService executor;

    public BloodLinkServer(int port, Path frontendDir, DonorStore store) throws IOException {
        this.store = store;
        this.frontendDir = frontendDir.toAbsolutePath().normalize();
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        this.executor = Executors.newVirtualThreadPerTaskExecutor();
        this.server.setExecutor(this.executor);
        registerRoutes();
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
        executor.shutdown();
    }

    public int getPort() {
        return server.getAddress().getPort();
    }

    private void registerRoutes() {
        server.createContext("/api/", this::handleApi);
        server.createContext("/", this::handleStatic);
    }

    private void handleApi(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        try {
            switch (path) {
                case "/api/health" -> handleHealth(exchange, method);
                case "/api/donors" -> handleDonors(exchange, method);
                case "/api/auth/register" -> handleRegister(exchange, method);
                case "/api/auth/login" -> handleLogin(exchange, method);
                case "/api/auth/logout" -> handleLogout(exchange, method);
                case "/api/me" -> handleMe(exchange, method);
                case "/api/me/availability" -> handleAvailability(exchange, method);
                case "/api/me/eligibility" -> handleEligibility(exchange, method);
                default -> HttpUtil.sendError(exchange, 404, "API endpoint not found");
            }
        } catch (HttpUtil.PayloadTooLargeException e) {
            HttpUtil.sendError(exchange, 413, e.getMessage());
        } catch (IllegalArgumentException e) {
            HttpUtil.sendError(exchange, 400, "Invalid JSON request body");
        } catch (Exception e) {
            e.printStackTrace();
            HttpUtil.sendError(exchange, 500, "Internal server error");
        }
    }

    private void handleHealth(HttpExchange exchange, String method) throws IOException {
        if (!"GET".equals(method)) {
            HttpUtil.sendError(exchange, 405, "Method not allowed");
            return;
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("ok", true);
        resp.put("totalDonors", store.totalDonorCount());
        resp.put("availableDonors", store.availableDonorCount());
        HttpUtil.sendJson(exchange, 200, resp);
    }

    private void handleDonors(HttpExchange exchange, String method) throws IOException {
        if (!"GET".equals(method)) {
            HttpUtil.sendError(exchange, 405, "Method not allowed");
            return;
        }
        Map<String, String> query = HttpUtil.parseQuery(exchange.getRequestURI().getRawQuery());
        String bloodGroup = query.getOrDefault("bloodGroup", "");
        String city = query.getOrDefault("city", "");
        boolean includeCompatible = Boolean.parseBoolean(query.getOrDefault("includeCompatible", "false"));
        String component = BloodCompatibility.normalizeComponent(query.getOrDefault("component", "rbc"));
        String sort = query.getOrDefault("sort", "match");
        Double userLat = parseNullableDouble(query.get("lat"));
        Double userLng = parseNullableDouble(query.get("lng"));

        if (!bloodGroup.isBlank() && !Donor.BLOOD_GROUPS.contains(bloodGroup)) {
            HttpUtil.sendError(exchange, 400, "Invalid blood group");
            return;
        }

        List<Donor> matches = store.searchAvailableDonors(bloodGroup, city, includeCompatible, component);
        List<Map<String, Object>> items = new ArrayList<>(matches.size());
        int exactCount = 0;
        int compatibleCount = 0;

        for (Donor d : matches) {
            Map<String, Object> item = d.toPublicMap();
            boolean isExact = bloodGroup.isBlank() || bloodGroup.equals(d.getBloodGroup());
            if (isExact) {
                exactCount++;
            } else {
                compatibleCount++;
            }
            item.put("matchType", isExact ? "exact" : "compatible");
            if (!bloodGroup.isBlank()) {
                item.put("compatibilityReason", BloodCompatibility.compatibilityReason(
                        d.getBloodGroup(), bloodGroup, component
                ));
            }
            if (userLat != null && userLng != null && d.getLat() != null && d.getLng() != null) {
                double distKm = BloodCompatibility.haversineKm(userLat, userLng, d.getLat(), d.getLng());
                item.put("distanceKm", Math.round(distKm * 10.0) / 10.0);
                item.put("etaMinutes", BloodCompatibility.estimateTravelMinutes(distKm));
            }
            items.add(item);
        }

        if ("eta".equalsIgnoreCase(sort)) {
            items.sort(Comparator
                    .comparing((Map<String, Object> m) -> m.get("etaMinutes") == null ? Integer.MAX_VALUE : ((Number) m.get("etaMinutes")).intValue())
                    .thenComparing(m -> "exact".equals(m.get("matchType")) ? 0 : 1)
                    .thenComparing(m -> String.valueOf(m.get("name")), String.CASE_INSENSITIVE_ORDER));
        } else {
            items.sort(Comparator
                    .comparing((Map<String, Object> m) -> "exact".equals(m.get("matchType")) ? 0 : 1)
                    .thenComparing(m -> m.get("etaMinutes") == null ? Integer.MAX_VALUE : ((Number) m.get("etaMinutes")).intValue())
                    .thenComparing(m -> String.valueOf(m.get("name")), String.CASE_INSENSITIVE_ORDER));
        }

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("donors", items);
        resp.put("count", items.size());
        resp.put("exactCount", exactCount);
        resp.put("compatibleCount", compatibleCount);
        resp.put("component", component);
        if (!bloodGroup.isBlank()) {
            resp.put("compatibleGroups", BloodCompatibility.compatibleDonorGroups(bloodGroup, component));
        }
        HttpUtil.sendJson(exchange, 200, resp);
    }

    private void handleRegister(HttpExchange exchange, String method) throws IOException {
        if (!"POST".equals(method)) {
            HttpUtil.sendError(exchange, 405, "Method not allowed");
            return;
        }
        Map<String, Object> body = HttpUtil.readJsonObject(exchange);
        DonorStore.RegistrationResult result = store.register(
                HttpUtil.asString(body, "name"),
                HttpUtil.asString(body, "email"),
                HttpUtil.asString(body, "phone"),
                HttpUtil.asString(body, "password"),
                HttpUtil.asString(body, "bloodGroup"),
                HttpUtil.asString(body, "city"),
                HttpUtil.asString(body, "area"),
                HttpUtil.asDouble(body, "lat"),
                HttpUtil.asDouble(body, "lng"),
                HttpUtil.asBoolean(body, "consent", false)
        );
        if (!result.isOk()) {
            int status = result.errors().containsKey("email")
                    && result.errors().size() == 1
                    && result.errors().get("email").contains("already exists") ? 409 : 400;
            Map<String, Object> err = new LinkedHashMap<>();
            err.put("error", "Please fix the highlighted fields");
            err.put("errors", result.errors());
            HttpUtil.sendJson(exchange, status, err);
            return;
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("donor", result.donor().toPrivateMap());
        HttpUtil.sendJson(exchange, 201, resp);
    }

    private void handleLogin(HttpExchange exchange, String method) throws IOException {
        if (!"POST".equals(method)) {
            HttpUtil.sendError(exchange, 405, "Method not allowed");
            return;
        }
        Map<String, Object> body = HttpUtil.readJsonObject(exchange);
        String email = HttpUtil.asString(body, "email");
        String password = HttpUtil.asString(body, "password");
        Optional<DonorStore.AuthSession> session = store.login(email, password);
        if (session.isEmpty()) {
            HttpUtil.sendError(exchange, 401, "Invalid email or password");
            return;
        }
        HttpUtil.setSessionCookie(exchange, SESSION_COOKIE, session.get().token(), SESSION_MAX_AGE_SECONDS);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("donor", session.get().donor().toPrivateMap());
        HttpUtil.sendJson(exchange, 200, resp);
    }

    private void handleLogout(HttpExchange exchange, String method) throws IOException {
        if (!"POST".equals(method)) {
            HttpUtil.sendError(exchange, 405, "Method not allowed");
            return;
        }
        String token = HttpUtil.getCookie(exchange, SESSION_COOKIE);
        store.logout(token);
        HttpUtil.setSessionCookie(exchange, SESSION_COOKIE, "", 0);
        HttpUtil.sendJson(exchange, 200, Map.of("ok", true));
    }

    private void handleMe(HttpExchange exchange, String method) throws IOException {
        Optional<Donor> authed = authenticateRequest(exchange);
        if (authed.isEmpty()) {
            HttpUtil.sendError(exchange, 401, "Log in to see your dashboard.");
            return;
        }
        Donor current = authed.get();
        switch (method) {
            case "GET" -> HttpUtil.sendJson(exchange, 200, Map.of("donor", current.toPrivateMap()));
            case "PUT" -> {
                Map<String, Object> body = HttpUtil.readJsonObject(exchange);
                String area = body.containsKey("area") ? HttpUtil.asString(body, "area") : current.getArea();
                Double lat = body.containsKey("lat") ? HttpUtil.asDouble(body, "lat") : current.getLat();
                Double lng = body.containsKey("lng") ? HttpUtil.asDouble(body, "lng") : current.getLng();
                DonorStore.UpdateResult res = store.updateProfile(
                        current.getId(),
                        HttpUtil.asString(body, "name"),
                        HttpUtil.asString(body, "phone"),
                        HttpUtil.asString(body, "bloodGroup"),
                        HttpUtil.asString(body, "city"),
                        area,
                        lat,
                        lng,
                        HttpUtil.asBoolean(body, "consent", current.isConsent())
                );
                if (res.notFound()) {
                    HttpUtil.sendError(exchange, 404, "Donor account not found");
                    return;
                }
                if (!res.isOk()) {
                    Map<String, Object> err = new LinkedHashMap<>();
                    err.put("error", "Please fix the highlighted fields");
                    err.put("errors", res.errors());
                    HttpUtil.sendJson(exchange, 400, err);
                    return;
                }
                HttpUtil.sendJson(exchange, 200, Map.of("donor", res.donor().toPrivateMap()));
            }
            case "DELETE" -> {
                store.deleteDonor(current.getId());
                HttpUtil.setSessionCookie(exchange, SESSION_COOKIE, "", 0);
                HttpUtil.sendJson(exchange, 200, Map.of("ok", true));
            }
            default -> HttpUtil.sendError(exchange, 405, "Method not allowed");
        }
    }

    private void handleAvailability(HttpExchange exchange, String method) throws IOException {
        if (!"PATCH".equals(method) && !"POST".equals(method)) {
            HttpUtil.sendError(exchange, 405, "Method not allowed");
            return;
        }
        Optional<Donor> authed = authenticateRequest(exchange);
        if (authed.isEmpty()) {
            HttpUtil.sendError(exchange, 401, "Log in to update availability.");
            return;
        }
        Map<String, Object> body = HttpUtil.readJsonObject(exchange);
        Boolean next = body.containsKey("available") ? HttpUtil.asBoolean(body, "available", true) : null;
        Optional<Donor> updated = store.setAvailability(authed.get().getId(), next);
        if (updated.isEmpty()) {
            HttpUtil.sendError(exchange, 404, "Donor account not found");
            return;
        }
        HttpUtil.sendJson(exchange, 200, Map.of("donor", updated.get().toPrivateMap()));
    }

    private void handleEligibility(HttpExchange exchange, String method) throws IOException {
        if (!"PUT".equals(method) && !"DELETE".equals(method)) {
            HttpUtil.sendError(exchange, 405, "Method not allowed");
            return;
        }
        Optional<Donor> authed = authenticateRequest(exchange);
        if (authed.isEmpty()) {
            HttpUtil.sendError(exchange, 401, "Log in to save eligibility reminders.");
            return;
        }
        Map<String, Object> reminder = null;
        if ("PUT".equals(method)) {
            Map<String, Object> body = HttpUtil.readJsonObject(exchange);
            String eligibleOn = HttpUtil.asString(body, "eligibleOn").trim();
            if (eligibleOn.isEmpty()) {
                HttpUtil.sendError(exchange, 400, "eligibleOn date is required");
                return;
            }
            reminder = new LinkedHashMap<>();
            reminder.put("eligibleOn", eligibleOn);
            reminder.put("notify", HttpUtil.asBoolean(body, "notify", true));
            reminder.put("summary", HttpUtil.asString(body, "summary"));
            if (body.get("reasons") instanceof List<?> list) {
                reminder.put("reasons", list);
            }
            reminder.put("savedAt", java.time.Instant.now().toString());
        }
        Optional<Donor> updated = store.updateEligibilityReminder(authed.get().getId(), reminder);
        if (updated.isEmpty()) {
            HttpUtil.sendError(exchange, 404, "Donor account not found");
            return;
        }
        HttpUtil.sendJson(exchange, 200, Map.of("donor", updated.get().toPrivateMap()));
    }

    private Optional<Donor> authenticateRequest(HttpExchange exchange) throws IOException {
        String token = HttpUtil.getCookie(exchange, SESSION_COOKIE);
        return store.authenticate(token);
    }

    private static Double parseNullableDouble(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            double val = Double.parseDouble(raw.trim());
            return Double.isFinite(val) ? val : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private void handleStatic(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod()) && !"HEAD".equals(exchange.getRequestMethod())) {
            HttpUtil.sendError(exchange, 405, "Method not allowed");
            return;
        }
        String rawPath = exchange.getRequestURI().getPath();
        String relPath = "/".equals(rawPath) ? "index.html" : rawPath.substring(1);
        Path target = frontendDir.resolve(relPath).normalize();
        if (!target.startsWith(frontendDir) || !Files.isRegularFile(target)) {
            target = frontendDir.resolve("index.html");
            if (!Files.isRegularFile(target)) {
                HttpUtil.sendError(exchange, 404, "Not found");
                return;
            }
        }
        byte[] content = Files.readAllBytes(target);
        HttpUtil.sendBytes(exchange, 200, contentTypeFor(target.getFileName().toString()), content);
    }

    private static String contentTypeFor(String filename) {
        if (filename.endsWith(".html")) {
            return "text/html; charset=utf-8";
        }
        if (filename.endsWith(".css")) {
            return "text/css; charset=utf-8";
        }
        if (filename.endsWith(".js")) {
            return "application/javascript; charset=utf-8";
        }
        if (filename.endsWith(".svg")) {
            return "image/svg+xml";
        }
        if (filename.endsWith(".json")) {
            return "application/json; charset=utf-8";
        }
        return "application/octet-stream";
    }
}
