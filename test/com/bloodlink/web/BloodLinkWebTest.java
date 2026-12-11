package com.bloodlink.web;

import com.bloodlink.web.server.BloodLinkServer;
import com.bloodlink.web.store.DonorStore;
import com.bloodlink.web.util.BloodCompatibility;
import com.bloodlink.web.util.JsonUtil;
import com.bloodlink.web.util.PasswordUtil;
import com.bloodlink.web.util.ValidationUtil;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Unit and live HTTP end-to-end tests for BloodLink backend and static frontend.
 */
public final class BloodLinkWebTest {
    private static int passed = 0;

    private BloodLinkWebTest() {
    }

    public static void main(String[] args) throws Exception {
        testPasswordUtil();
        testJsonUtil();
        testValidationUtil();
        testBloodCompatibility();
        testHttpEndToEnd();
        System.out.println("ALL TESTS PASSED (" + passed + " assertions)");
    }

    private static void testPasswordUtil() {
        String h1 = PasswordUtil.hash("Secret123");
        String h2 = PasswordUtil.hash("Secret123");
        assertTrue(!h1.equals(h2), "Salts must produce distinct hashes");
        assertTrue(PasswordUtil.verify("Secret123", h1), "Valid password must verify");
        assertTrue(!PasswordUtil.verify("WrongPass", h1), "Wrong password must fail");
        assertTrue(!PasswordUtil.verify("Secret123", "invalid"), "Malformed hash must fail");
    }

    private static void testJsonUtil() {
        Map<String, Object> input = Map.of(
                "name", "Asha \"R\"",
                "count", 3L,
                "active", true,
                "tags", List.of("O+", "Bengaluru")
        );
        String json = JsonUtil.stringify(input);
        Map<String, Object> parsed = JsonUtil.parseObject(json);
        assertEquals("Asha \"R\"", parsed.get("name"), "JSON string unescaping");
        assertEquals(3L, parsed.get("count"), "JSON integer parsing");
        assertEquals(Boolean.TRUE, parsed.get("active"), "JSON boolean parsing");
    }

    private static void testValidationUtil() {
        Map<String, String> errs = ValidationUtil.validateDonorFields("", "bad", "12", "123", "XX", "", true);
        assertTrue(errs.containsKey("name"), "Name required");
        assertTrue(errs.containsKey("email"), "Email validation");
        assertTrue(errs.containsKey("phone"), "Phone validation");
        assertTrue(errs.containsKey("password"), "Password min length");
        assertTrue(errs.containsKey("bloodGroup"), "Blood group validation");
        assertTrue(errs.containsKey("city"), "City required");

        Map<String, String> valid = ValidationUtil.validateDonorFields(
                "Priya", "priya@example.org", "+91 9876543210", "pass123", "O+", "Bengaluru", true
        );
        assertTrue(valid.isEmpty(), "Valid fields should produce zero errors");
    }

    private static void testBloodCompatibility() {
        List<String> aNegRbc = BloodCompatibility.compatibleDonorGroups("A-", "rbc");
        assertEquals(List.of("A-", "O-"), aNegRbc, "A- RBC compatible donors");
        assertTrue(BloodCompatibility.compatibleDonorGroups("AB+", "rbc").size() == 8, "AB+ universal RBC recipient");
        assertEquals(List.of("A-", "AB-"), BloodCompatibility.compatibleDonorGroups("A-", "platelets"), "A- platelet compatible donors");
        assertEquals("O- is a universal red cell donor", BloodCompatibility.compatibilityReason("O-", "A-", "rbc"), "O- reason");

        double dist = BloodCompatibility.haversineKm(12.9784, 77.6408, 12.9352, 77.6245);
        assertTrue(dist > 4.0 && dist < 6.5, "Haversine distance Bengaluru neighborhoods");
        int peakMins = BloodCompatibility.estimateTravelMinutes(5.0, 9);
        int offPeakMins = BloodCompatibility.estimateTravelMinutes(5.0, 14);
        assertTrue(peakMins > offPeakMins, "Peak hour traffic ETA exceeds off-peak ETA");
    }

    private static void testHttpEndToEnd() throws Exception {
        Path tempData = Files.createTempDirectory("bloodlink-web-test");
        Path frontendDir = Path.of("frontend").toAbsolutePath().normalize();
        DonorStore store = new DonorStore(tempData, false);
        BloodLinkServer server = new BloodLinkServer(0, frontendDir, store);
        server.start();
        String baseUrl = "http://127.0.0.1:" + server.getPort();

        try {
            HttpClient client = HttpClient.newBuilder()
                    .cookieHandler(new CookieManager())
                    .build();

            // 1. Static frontend assets
            HttpResponse<String> home = get(client, baseUrl + "/");
            assertEquals(200, home.statusCode(), "GET / status");
            assertTrue(home.body().contains("BloodLink"), "GET / serves HTML");
            assertEquals(200, get(client, baseUrl + "/styles.css").statusCode(), "GET /styles.css status");
            assertEquals(200, get(client, baseUrl + "/app.js").statusCode(), "GET /app.js status");
            assertEquals(200, get(client, baseUrl + "/compatibility.js").statusCode(), "GET /compatibility.js status");
            assertEquals(200, get(client, baseUrl + "/screener.js").statusCode(), "GET /screener.js status");

            // 2. Health check
            HttpResponse<String> health = get(client, baseUrl + "/api/health");
            assertEquals(200, health.statusCode(), "Health status");
            assertEquals(Boolean.TRUE, JsonUtil.parseObject(health.body()).get("ok"), "Health ok");

            // 3. Invalid registration returns 400 with field errors
            HttpResponse<String> badReg = post(client, baseUrl + "/api/auth/register", Map.of(
                    "name", "", "email", "nope", "phone", "1", "password", "123", "bloodGroup", "", "city", "", "consent", false
            ));
            assertEquals(400, badReg.statusCode(), "Invalid registration returns 400");

            // 4. Register donor 1 (O+ in Indiranagar with coords & consent)
            HttpResponse<String> reg1 = post(client, baseUrl + "/api/auth/register", Map.of(
                    "name", "Kiran Rao",
                    "email", "kiran@example.org",
                    "phone", "+91 9900112233",
                    "password", "secret123",
                    "bloodGroup", "O+",
                    "city", "Bengaluru",
                    "area", "Indiranagar",
                    "lat", 12.9784,
                    "lng", 77.6408,
                    "consent", true
            ));
            assertEquals(201, reg1.statusCode(), "Register donor 1 returns 201");
            Map<String, Object> reg1Body = JsonUtil.parseObject(reg1.body());
            @SuppressWarnings("unchecked")
            Map<String, Object> donor1 = (Map<String, Object>) reg1Body.get("donor");
            assertTrue(!donor1.containsKey("passwordHash"), "Response never exposes passwordHash");

            // 5. Duplicate email returns 409
            HttpResponse<String> dupReg = post(client, baseUrl + "/api/auth/register", Map.of(
                    "name", "Kiran Clone",
                    "email", "KIRAN@example.org",
                    "phone", "+91 9900112233",
                    "password", "secret123",
                    "bloodGroup", "O+",
                    "city", "Bengaluru",
                    "consent", true
            ));
            assertEquals(409, dupReg.statusCode(), "Duplicate email returns 409");

            // 6. Register donor 2 (O- in Koramangala without contact consent) and donor 3 (A- far away, no coords)
            assertEquals(201, post(client, baseUrl + "/api/auth/register", Map.of(
                    "name", "Neha Sen",
                    "email", "neha@example.org",
                    "phone", "+91 9811122233",
                    "password", "secret123",
                    "bloodGroup", "O-",
                    "city", "Bengaluru",
                    "area", "Koramangala",
                    "lat", 12.9352,
                    "lng", 77.6245,
                    "consent", false
            )).statusCode(), "Register donor 2 returns 201");

            assertEquals(201, post(client, baseUrl + "/api/auth/register", Map.of(
                    "name", "Vikram Das",
                    "email", "vikram@example.org",
                    "phone", "+91 9811122244",
                    "password", "secret123",
                    "bloodGroup", "A-",
                    "city", "Bengaluru",
                    "consent", true
            )).statusCode(), "Register donor 3 returns 201");

            // 7. Exact vs Compatible search + distance/ETA sorting
            HttpResponse<String> exactOnly = get(client, baseUrl + "/api/donors?bloodGroup=A-&city=bengaluru&includeCompatible=false");
            assertEquals(200, exactOnly.statusCode(), "Exact donor search returns 200");
            assertEquals(1L, JsonUtil.parseObject(exactOnly.body()).get("count"), "Only 1 exact A- donor");

            HttpResponse<String> withCompat = get(
                    client,
                    baseUrl + "/api/donors?bloodGroup=A-&city=bengaluru&includeCompatible=true&component=rbc&lat=12.9300&lng=77.6200&sort=eta"
            );
            assertEquals(200, withCompat.statusCode(), "Compatible donor search returns 200");
            Map<String, Object> compatBody = JsonUtil.parseObject(withCompat.body());
            assertEquals(2L, compatBody.get("count"), "A- exact + O- compatible backup");
            assertEquals(1L, compatBody.get("exactCount"), "1 exact donor");
            assertEquals(1L, compatBody.get("compatibleCount"), "1 compatible backup donor");

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> found = (List<Map<String, Object>>) compatBody.get("donors");
            // With sort=eta from Koramangala, Neha (O- with coords nearby) should come before Vikram (A- with no coords)
            assertEquals("Neha Sen", found.get(0).get("name"), "Fastest to reach sorts Neha first");
            assertEquals("compatible", found.get(0).get("matchType"), "Neha marked compatible");
            assertTrue(found.get(0).get("etaMinutes") != null, "Neha has etaMinutes");
            assertTrue(!found.get(0).containsKey("phone") && !found.get(0).containsKey("email"), "Non-consented donor still hides phone & email");
            assertEquals("Vikram Das", found.get(1).get("name"), "Vikram without coords sorted after Neha");
            assertTrue(found.get(1).get("etaMinutes") == null, "Missing coords omits etaMinutes");

            // 8. Unauthenticated /api/me returns 401
            assertEquals(401, get(client, baseUrl + "/api/me").statusCode(), "Unauthenticated /api/me returns 401");

            // 9. Wrong password returns 401
            assertEquals(401, post(client, baseUrl + "/api/auth/login", Map.of(
                    "email", "kiran@example.org", "password", "wrongpass"
            )).statusCode(), "Wrong password returns 401");

            // 10. Valid login sets cookie & /api/me works
            assertEquals(200, post(client, baseUrl + "/api/auth/login", Map.of(
                    "email", "kiran@example.org", "password", "secret123"
            )).statusCode(), "Valid login returns 200");
            assertEquals(200, get(client, baseUrl + "/api/me").statusCode(), "Authenticated /api/me returns 200");

            // 11. Eligibility reminder PUT & DELETE persistence
            HttpResponse<String> remPut = sendJson(client, "PUT", baseUrl + "/api/me/eligibility", Map.of(
                    "eligibleOn", "2027-03-15",
                    "notify", true,
                    "summary", "Eligible on Mon, Mar 15, 2027",
                    "reasons", List.of("90-day recovery after whole blood donation")
            ));
            assertEquals(200, remPut.statusCode(), "PUT /api/me/eligibility returns 200");
            @SuppressWarnings("unchecked")
            Map<String, Object> remDonor = (Map<String, Object>) JsonUtil.parseObject(remPut.body()).get("donor");
            @SuppressWarnings("unchecked")
            Map<String, Object> savedRem = (Map<String, Object>) remDonor.get("eligibilityReminder");
            assertEquals("2027-03-15", savedRem.get("eligibleOn"), "Reminder date persisted");

            // 12. Toggle availability off hides donor from search
            assertEquals(200, sendJson(client, "PATCH", baseUrl + "/api/me/availability", Map.of("available", false)).statusCode(),
                    "PATCH availability returns 200");
            HttpResponse<String> search2 = get(client, baseUrl + "/api/donors?bloodGroup=O%2B&city=Bengaluru");
            assertEquals(0L, JsonUtil.parseObject(search2.body()).get("count"), "Unavailable donor excluded from search");

            // 13. Update profile persists to disk
            assertEquals(200, sendJson(client, "PUT", baseUrl + "/api/me", Map.of(
                    "name", "Kiran R",
                    "phone", "+91 9900112244",
                    "bloodGroup", "AB+",
                    "city", "Mysuru",
                    "area", "Gokulam",
                    "consent", false
            )).statusCode(), "PUT /api/me returns 200");

            DonorStore reloaded = new DonorStore(tempData, false);
            assertEquals(3, reloaded.totalDonorCount(), "Reloaded store keeps all 3 donors");
            DonorStore.AuthSession reloadedSession = reloaded.login("kiran@example.org", "secret123").orElseThrow();
            assertEquals("Mysuru", reloadedSession.donor().getCity(), "Updated city persisted to disk");
            assertEquals("Gokulam", reloadedSession.donor().getArea(), "Updated area persisted to disk");
            assertEquals("2027-03-15", reloadedSession.donor().getEligibilityReminder().get("eligibleOn"),
                    "Eligibility reminder persisted across reload");

            // Clear reminder
            assertEquals(200, sendJson(client, "DELETE", baseUrl + "/api/me/eligibility", null).statusCode(),
                    "DELETE /api/me/eligibility returns 200");

            // 14. Logout invalidates session
            assertEquals(200, post(client, baseUrl + "/api/auth/logout", Map.of()).statusCode(), "Logout returns 200");
            assertEquals(401, get(client, baseUrl + "/api/me").statusCode(), "Session cleared after logout");

            // 15. Login and delete account
            assertEquals(200, post(client, baseUrl + "/api/auth/login", Map.of(
                    "email", "kiran@example.org", "password", "secret123"
            )).statusCode(), "Re-login before delete");
            assertEquals(200, sendJson(client, "DELETE", baseUrl + "/api/me", null).statusCode(), "DELETE /api/me returns 200");
            assertEquals(401, get(client, baseUrl + "/api/me").statusCode(), "Session removed after delete");
            assertEquals(401, post(client, baseUrl + "/api/auth/login", Map.of(
                    "email", "kiran@example.org", "password", "secret123"
            )).statusCode(), "Deleted donor cannot log in");
        } finally {
            server.stop();
            deleteRecursively(tempData);
        }
    }

    private static HttpResponse<String> get(HttpClient client, String url) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).GET().build();
        return client.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> post(HttpClient client, String url, Map<String, Object> body)
            throws IOException, InterruptedException {
        return sendJson(client, "POST", url, body);
    }

    private static HttpResponse<String> sendJson(HttpClient client, String method, String url, Map<String, Object> body)
            throws IOException, InterruptedException {
        HttpRequest.BodyPublisher publisher = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(JsonUtil.stringify(body));
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .method(method, publisher)
                .build();
        return client.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("Assertion failed: " + message);
        }
        passed++;
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + " (expected=" + expected + ", actual=" + actual + ")");
        }
        passed++;
    }
}
