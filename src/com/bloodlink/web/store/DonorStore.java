package com.bloodlink.web.store;

import com.bloodlink.web.model.Donor;
import com.bloodlink.web.util.BloodCompatibility;
import com.bloodlink.web.util.JsonUtil;
import com.bloodlink.web.util.PasswordUtil;
import com.bloodlink.web.util.ValidationUtil;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Thread-safe JSON-file-backed store for donors and authentication sessions.
 */
public class DonorStore {
    private static final long SESSION_DAYS = 7;

    private final Path donorsFile;
    private final Path sessionsFile;
    private final Map<String, Donor> donorsById = new LinkedHashMap<>();
    private final Map<String, SessionRecord> sessionsByToken = new LinkedHashMap<>();

    public DonorStore(Path dataDir, boolean seedSampleData) throws IOException {
        Files.createDirectories(dataDir);
        this.donorsFile = dataDir.resolve("donors.json");
        this.sessionsFile = dataDir.resolve("sessions.json");
        loadDonors();
        loadSessions();
        if (seedSampleData && !Files.exists(donorsFile)) {
            seedDefaults();
        }
    }

    public synchronized RegistrationResult register(
            String name,
            String email,
            String phone,
            String password,
            String bloodGroup,
            String city,
            boolean consent
    ) throws IOException {
        return register(name, email, phone, password, bloodGroup, city, "", null, null, consent);
    }

    public synchronized RegistrationResult register(
            String name,
            String email,
            String phone,
            String password,
            String bloodGroup,
            String city,
            String area,
            Double lat,
            Double lng,
            boolean consent
    ) throws IOException {
        Map<String, String> errors = ValidationUtil.validateDonorFields(
                name, email, phone, password, bloodGroup, city, true
        );
        String cleanEmail = ValidationUtil.trimToEmpty(email).toLowerCase(Locale.ROOT);
        if (!errors.containsKey("email") && findByEmailInternal(cleanEmail).isPresent()) {
            errors.put("email", "An account with this email already exists");
        }
        if (!errors.isEmpty()) {
            return RegistrationResult.validationError(errors);
        }

        String now = Instant.now().toString();
        Donor donor = new Donor(
                UUID.randomUUID().toString(),
                ValidationUtil.trimToEmpty(name),
                cleanEmail,
                ValidationUtil.trimToEmpty(phone),
                PasswordUtil.hash(password),
                bloodGroup,
                ValidationUtil.trimToEmpty(city),
                ValidationUtil.trimToEmpty(area),
                validCoord(lat, -90, 90),
                validCoord(lng, -180, 180),
                true,
                consent,
                null,
                now,
                now
        );
        donorsById.put(donor.getId(), donor);
        persistDonors();
        return RegistrationResult.success(donor);
    }

    public synchronized Optional<AuthSession> login(String email, String password) throws IOException {
        String cleanEmail = ValidationUtil.trimToEmpty(email).toLowerCase(Locale.ROOT);
        Optional<Donor> maybeDonor = findByEmailInternal(cleanEmail);
        if (maybeDonor.isEmpty()) {
            return Optional.empty();
        }
        Donor donor = maybeDonor.get();
        if (!PasswordUtil.verify(password == null ? "" : password, donor.getPasswordHash())) {
            return Optional.empty();
        }
        purgeExpiredSessions();
        String token = PasswordUtil.randomToken(32);
        String expiresAt = Instant.now().plus(SESSION_DAYS, ChronoUnit.DAYS).toString();
        sessionsByToken.put(token, new SessionRecord(donor.getId(), expiresAt));
        persistSessions();
        return Optional.of(new AuthSession(token, donor));
    }

    public synchronized void logout(String token) throws IOException {
        if (token != null && sessionsByToken.remove(token) != null) {
            persistSessions();
        }
    }

    public synchronized Optional<Donor> authenticate(String token) throws IOException {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        SessionRecord session = sessionsByToken.get(token);
        if (session == null) {
            return Optional.empty();
        }
        if (Instant.parse(session.expiresAt()).isBefore(Instant.now())) {
            sessionsByToken.remove(token);
            persistSessions();
            return Optional.empty();
        }
        Donor donor = donorsById.get(session.donorId());
        if (donor == null) {
            sessionsByToken.remove(token);
            persistSessions();
            return Optional.empty();
        }
        return Optional.of(copyDonor(donor));
    }

    public synchronized UpdateResult updateProfile(
            String donorId,
            String name,
            String phone,
            String bloodGroup,
            String city,
            boolean consent
    ) throws IOException {
        Donor existing = donorsById.get(donorId);
        if (existing == null) {
            return UpdateResult.missing();
        }
        return updateProfile(
                donorId, name, phone, bloodGroup, city,
                existing.getArea(), existing.getLat(), existing.getLng(), consent
        );
    }

    public synchronized UpdateResult updateProfile(
            String donorId,
            String name,
            String phone,
            String bloodGroup,
            String city,
            String area,
            Double lat,
            Double lng,
            boolean consent
    ) throws IOException {
        Donor existing = donorsById.get(donorId);
        if (existing == null) {
            return UpdateResult.missing();
        }
        Map<String, String> errors = ValidationUtil.validateDonorFields(
                name, existing.getEmail(), phone, null, bloodGroup, city, false
        );
        if (!errors.isEmpty()) {
            return UpdateResult.validationError(errors);
        }

        existing.setName(ValidationUtil.trimToEmpty(name));
        existing.setPhone(ValidationUtil.trimToEmpty(phone));
        existing.setBloodGroup(bloodGroup);
        existing.setCity(ValidationUtil.trimToEmpty(city));
        existing.setArea(ValidationUtil.trimToEmpty(area));
        existing.setLat(validCoord(lat, -90, 90));
        existing.setLng(validCoord(lng, -180, 180));
        existing.setConsent(consent);
        existing.setUpdatedAt(Instant.now().toString());
        persistDonors();
        return UpdateResult.success(copyDonor(existing));
    }

    public synchronized Optional<Donor> updateEligibilityReminder(
            String donorId,
            Map<String, Object> reminder
    ) throws IOException {
        Donor existing = donorsById.get(donorId);
        if (existing == null) {
            return Optional.empty();
        }
        existing.setEligibilityReminder(reminder);
        existing.setUpdatedAt(Instant.now().toString());
        persistDonors();
        return Optional.of(copyDonor(existing));
    }

    public synchronized Optional<Donor> setAvailability(String donorId, Boolean available) throws IOException {
        Donor existing = donorsById.get(donorId);
        if (existing == null) {
            return Optional.empty();
        }
        boolean next = available != null ? available : !existing.isAvailable();
        existing.setAvailable(next);
        existing.setUpdatedAt(Instant.now().toString());
        persistDonors();
        return Optional.of(copyDonor(existing));
    }

    public synchronized boolean deleteDonor(String donorId) throws IOException {
        Donor removed = donorsById.remove(donorId);
        if (removed == null) {
            return false;
        }
        sessionsByToken.entrySet().removeIf(entry -> donorId.equals(entry.getValue().donorId()));
        persistDonors();
        persistSessions();
        return true;
    }

    public synchronized List<Donor> searchAvailableDonors(String bloodGroup, String city) {
        return searchAvailableDonors(bloodGroup, city, false, "rbc");
    }

    public synchronized List<Donor> searchAvailableDonors(
            String bloodGroup,
            String city,
            boolean includeCompatible,
            String component
    ) {
        String cleanBg = ValidationUtil.trimToEmpty(bloodGroup);
        String cleanCity = ValidationUtil.trimToEmpty(city).toLowerCase(Locale.ROOT);
        List<String> acceptedGroups = cleanBg.isEmpty()
                ? List.of()
                : (includeCompatible
                        ? BloodCompatibility.compatibleDonorGroups(cleanBg, component)
                        : List.of(cleanBg));

        List<Donor> matches = new ArrayList<>();
        for (Donor donor : donorsById.values()) {
            if (!donor.isAvailable()) {
                continue;
            }
            if (!cleanBg.isEmpty() && !acceptedGroups.contains(donor.getBloodGroup())) {
                continue;
            }
            if (!cleanCity.isEmpty() && !donor.getCity().toLowerCase(Locale.ROOT).equals(cleanCity)) {
                continue;
            }
            matches.add(copyDonor(donor));
        }
        matches.sort(Comparator.comparing(Donor::getName, String.CASE_INSENSITIVE_ORDER));
        return matches;
    }

    public synchronized int totalDonorCount() {
        return donorsById.size();
    }

    public synchronized int availableDonorCount() {
        int count = 0;
        for (Donor donor : donorsById.values()) {
            if (donor.isAvailable()) {
                count++;
            }
        }
        return count;
    }

    private Optional<Donor> findByEmailInternal(String lowerEmail) {
        for (Donor donor : donorsById.values()) {
            if (donor.getEmail().equalsIgnoreCase(lowerEmail)) {
                return Optional.of(donor);
            }
        }
        return Optional.empty();
    }

    private void purgeExpiredSessions() {
        Instant now = Instant.now();
        sessionsByToken.entrySet().removeIf(entry -> Instant.parse(entry.getValue().expiresAt()).isBefore(now));
    }

    private void loadDonors() throws IOException {
        if (!Files.exists(donorsFile)) {
            return;
        }
        String raw = Files.readString(donorsFile, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return;
        }
        Object parsed = JsonUtil.parse(raw);
        if (!(parsed instanceof List<?> list)) {
            throw new IOException("Corrupt donors.json: expected JSON array");
        }
        for (Object item : list) {
            if (item instanceof Map<?, ?> rawMap) {
                Map<String, Object> typed = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
                    typed.put(String.valueOf(entry.getKey()), entry.getValue());
                }
                Donor donor = Donor.fromMap(typed);
                if (!donor.getId().isEmpty()) {
                    donorsById.put(donor.getId(), donor);
                }
            }
        }
    }

    private void loadSessions() throws IOException {
        if (!Files.exists(sessionsFile)) {
            return;
        }
        String raw = Files.readString(sessionsFile, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return;
        }
        Object parsed = JsonUtil.parse(raw);
        if (!(parsed instanceof Map<?, ?> map)) {
            throw new IOException("Corrupt sessions.json: expected JSON object");
        }
        Instant now = Instant.now();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String token = String.valueOf(entry.getKey());
            if (entry.getValue() instanceof Map<?, ?> sMap) {
                String donorId = sMap.get("donorId") == null ? "" : String.valueOf(sMap.get("donorId"));
                String expiresAt = sMap.get("expiresAt") == null ? "" : String.valueOf(sMap.get("expiresAt"));
                if (!donorId.isEmpty() && !expiresAt.isEmpty() && !Instant.parse(expiresAt).isBefore(now)) {
                    sessionsByToken.put(token, new SessionRecord(donorId, expiresAt));
                }
            }
        }
    }

    private void persistDonors() throws IOException {
        List<Map<String, Object>> payload = new ArrayList<>();
        for (Donor donor : donorsById.values()) {
            payload.add(donor.toStorageMap());
        }
        atomicWrite(donorsFile, JsonUtil.stringify(payload));
    }

    private void persistSessions() throws IOException {
        Map<String, Object> payload = new LinkedHashMap<>();
        for (Map.Entry<String, SessionRecord> entry : sessionsByToken.entrySet()) {
            Map<String, Object> rec = new LinkedHashMap<>();
            rec.put("donorId", entry.getValue().donorId());
            rec.put("expiresAt", entry.getValue().expiresAt());
            payload.put(entry.getKey(), rec);
        }
        atomicWrite(sessionsFile, JsonUtil.stringify(payload));
    }

    private static void atomicWrite(Path target, String content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void seedDefaults() throws IOException {
        String now = Instant.now().toString();
        String demoHash = PasswordUtil.hash("Donor@123");
        List<Donor> samples = List.of(
                new Donor(
                        UUID.randomUUID().toString(),
                        "Aarav Sharma",
                        "aarav.sharma@example.org",
                        "+91 9845011223",
                        demoHash,
                        "O+",
                        "Bengaluru",
                        "Indiranagar",
                        12.9784,
                        77.6408,
                        true,
                        true,
                        null,
                        now,
                        now
                ),
                new Donor(
                        UUID.randomUUID().toString(),
                        "Meera Nair",
                        "meera.nair@example.org",
                        "+91 9880144556",
                        demoHash,
                        "A+",
                        "Bengaluru",
                        "Koramangala",
                        12.9352,
                        77.6245,
                        true,
                        true,
                        null,
                        now,
                        now
                ),
                new Donor(
                        UUID.randomUUID().toString(),
                        "Rohan Kulkarni",
                        "rohan.kulkarni@example.org",
                        "+91 9820177889",
                        demoHash,
                        "B+",
                        "Mumbai",
                        "Andheri West",
                        19.1364,
                        72.8296,
                        true,
                        true,
                        null,
                        now,
                        now
                ),
                new Donor(
                        UUID.randomUUID().toString(),
                        "Ananya Verma",
                        "ananya.verma@example.org",
                        "+91 9811199002",
                        demoHash,
                        "O-",
                        "Delhi",
                        "Connaught Place",
                        28.6315,
                        77.2167,
                        true,
                        false,
                        null,
                        now,
                        now
                )
        );
        for (Donor d : samples) {
            donorsById.put(d.getId(), d);
        }
        persistDonors();
    }

    private static Double validCoord(Double val, double min, double max) {
        if (val == null || Double.isNaN(val) || Double.isInfinite(val)) {
            return null;
        }
        return (val >= min && val <= max) ? val : null;
    }

    private static Donor copyDonor(Donor source) {
        return new Donor(
                source.getId(),
                source.getName(),
                source.getEmail(),
                source.getPhone(),
                source.getPasswordHash(),
                source.getBloodGroup(),
                source.getCity(),
                source.getArea(),
                source.getLat(),
                source.getLng(),
                source.isAvailable(),
                source.isConsent(),
                source.getEligibilityReminder(),
                source.getCreatedAt(),
                source.getUpdatedAt()
        );
    }

    public record SessionRecord(String donorId, String expiresAt) {
    }

    public record AuthSession(String token, Donor donor) {
    }

    public record RegistrationResult(Donor donor, Map<String, String> errors) {
        static RegistrationResult success(Donor donor) {
            return new RegistrationResult(donor, Map.of());
        }

        static RegistrationResult validationError(Map<String, String> errors) {
            return new RegistrationResult(null, errors);
        }

        public boolean isOk() {
            return donor != null;
        }
    }

    public record UpdateResult(Donor donor, Map<String, String> errors, boolean notFound) {
        static UpdateResult success(Donor donor) {
            return new UpdateResult(donor, Map.of(), false);
        }

        static UpdateResult validationError(Map<String, String> errors) {
            return new UpdateResult(null, errors, false);
        }

        static UpdateResult missing() {
            return new UpdateResult(null, Map.of(), true);
        }

        public boolean isOk() {
            return donor != null;
        }
    }
}
