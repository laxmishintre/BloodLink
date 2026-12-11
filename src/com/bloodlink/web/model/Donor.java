package com.bloodlink.web.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Represents a registered blood donor account and profile.
 */
public class Donor {
    public static final List<String> BLOOD_GROUPS = List.of(
            "A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-"
    );

    private String id;
    private String name;
    private String email;
    private String phone;
    private String passwordHash;
    private String bloodGroup;
    private String city;
    private String area;
    private Double lat;
    private Double lng;
    private boolean available;
    private boolean consent;
    private Map<String, Object> eligibilityReminder;
    private String createdAt;
    private String updatedAt;

    public Donor() {
    }

    public Donor(
            String id,
            String name,
            String email,
            String phone,
            String passwordHash,
            String bloodGroup,
            String city,
            String area,
            Double lat,
            Double lng,
            boolean available,
            boolean consent,
            Map<String, Object> eligibilityReminder,
            String createdAt,
            String updatedAt
    ) {
        this.id = id;
        this.name = name;
        this.email = email;
        this.phone = phone;
        this.passwordHash = passwordHash;
        this.bloodGroup = bloodGroup;
        this.city = city;
        this.area = area == null ? "" : area;
        this.lat = lat;
        this.lng = lng;
        this.available = available;
        this.consent = consent;
        this.eligibilityReminder = eligibilityReminder == null ? null : new LinkedHashMap<>(eligibilityReminder);
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getBloodGroup() {
        return bloodGroup;
    }

    public void setBloodGroup(String bloodGroup) {
        this.bloodGroup = bloodGroup;
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public String getArea() {
        return area;
    }

    public void setArea(String area) {
        this.area = area == null ? "" : area;
    }

    public Double getLat() {
        return lat;
    }

    public void setLat(Double lat) {
        this.lat = lat;
    }

    public Double getLng() {
        return lng;
    }

    public void setLng(Double lng) {
        this.lng = lng;
    }

    public boolean isAvailable() {
        return available;
    }

    public void setAvailable(boolean available) {
        this.available = available;
    }

    public boolean isConsent() {
        return consent;
    }

    public void setConsent(boolean consent) {
        this.consent = consent;
    }

    public Map<String, Object> getEligibilityReminder() {
        return eligibilityReminder;
    }

    public void setEligibilityReminder(Map<String, Object> eligibilityReminder) {
        this.eligibilityReminder = eligibilityReminder == null ? null : new LinkedHashMap<>(eligibilityReminder);
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }

    /**
     * Full donor record for persistence (includes passwordHash).
     */
    public Map<String, Object> toStorageMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("name", name);
        map.put("email", email);
        map.put("phone", phone);
        map.put("passwordHash", passwordHash);
        map.put("bloodGroup", bloodGroup);
        map.put("city", city);
        map.put("area", area == null ? "" : area);
        if (lat != null) {
            map.put("lat", lat);
        }
        if (lng != null) {
            map.put("lng", lng);
        }
        map.put("available", available);
        map.put("consent", consent);
        if (eligibilityReminder != null) {
            map.put("eligibilityReminder", eligibilityReminder);
        }
        map.put("createdAt", createdAt);
        map.put("updatedAt", updatedAt);
        return map;
    }

    /**
     * Authenticated donor view (never exposes passwordHash).
     */
    public Map<String, Object> toPrivateMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("name", name);
        map.put("email", email);
        map.put("phone", phone);
        map.put("bloodGroup", bloodGroup);
        map.put("city", city);
        map.put("area", area == null ? "" : area);
        if (lat != null) {
            map.put("lat", lat);
        }
        if (lng != null) {
            map.put("lng", lng);
        }
        map.put("available", available);
        map.put("consent", consent);
        if (eligibilityReminder != null) {
            map.put("eligibilityReminder", eligibilityReminder);
        }
        map.put("createdAt", createdAt);
        map.put("updatedAt", updatedAt);
        return map;
    }

    /**
     * Public search result view. Respects contact consent by omitting phone and email
     * when consent is false.
     */
    public Map<String, Object> toPublicMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("name", name);
        map.put("bloodGroup", bloodGroup);
        map.put("city", city);
        map.put("area", area == null ? "" : area);
        if (lat != null) {
            map.put("lat", lat);
        }
        if (lng != null) {
            map.put("lng", lng);
        }
        map.put("available", available);
        map.put("consent", consent);
        if (consent) {
            map.put("phone", phone);
            map.put("email", email);
        }
        return map;
    }

    @SuppressWarnings("unchecked")
    public static Donor fromMap(Map<String, Object> map) {
        Map<String, Object> reminder = null;
        Object rawReminder = map.get("eligibilityReminder");
        if (rawReminder instanceof Map<?, ?> rm) {
            reminder = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : rm.entrySet()) {
                reminder.put(String.valueOf(e.getKey()), e.getValue());
            }
        }
        return new Donor(
                asString(map.get("id")),
                asString(map.get("name")),
                asString(map.get("email")),
                asString(map.get("phone")),
                asString(map.get("passwordHash")),
                asString(map.get("bloodGroup")),
                asString(map.get("city")),
                asString(map.get("area")),
                asDouble(map.get("lat")),
                asDouble(map.get("lng")),
                Boolean.TRUE.equals(map.get("available")),
                Boolean.TRUE.equals(map.get("consent")),
                reminder,
                asString(map.get("createdAt")),
                asString(map.get("updatedAt"))
        );
    }

    private static String asString(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static Double asDouble(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
