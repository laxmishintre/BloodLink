package com.bloodlink.web.util;

import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Medical RBC & platelet compatibility rules and Haversine/urban-traffic ETA helpers.
 */
public final class BloodCompatibility {
    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double URBAN_ROAD_DETOUR_FACTOR = 1.3;

    private static final Map<String, List<String>> RBC_DONORS_FOR_RECIPIENT = Map.of(
            "O-", List.of("O-"),
            "O+", List.of("O+", "O-"),
            "A-", List.of("A-", "O-"),
            "A+", List.of("A+", "A-", "O+", "O-"),
            "B-", List.of("B-", "O-"),
            "B+", List.of("B+", "B-", "O+", "O-"),
            "AB-", List.of("AB-", "A-", "B-", "O-"),
            "AB+", List.of("AB+", "AB-", "A+", "A-", "B+", "B-", "O+", "O-")
    );

    private static final Map<String, List<String>> PLATELET_DONORS_FOR_RECIPIENT = Map.of(
            "O-", List.of("O-", "A-", "B-", "AB-"),
            "O+", List.of("O+", "O-", "A+", "A-", "B+", "B-", "AB+", "AB-"),
            "A-", List.of("A-", "AB-"),
            "A+", List.of("A+", "A-", "AB+", "AB-"),
            "B-", List.of("B-", "AB-"),
            "B+", List.of("B+", "B-", "AB+", "AB-"),
            "AB-", List.of("AB-"),
            "AB+", List.of("AB+", "AB-")
    );

    private BloodCompatibility() {
    }

    public static String normalizeComponent(String component) {
        if (component != null && "platelets".equalsIgnoreCase(component.trim())) {
            return "platelets";
        }
        return "rbc";
    }

    public static List<String> compatibleDonorGroups(String recipientGroup, String component) {
        if (recipientGroup == null || recipientGroup.isBlank()) {
            return List.of();
        }
        String normComponent = normalizeComponent(component);
        Map<String, List<String>> table = "platelets".equals(normComponent)
                ? PLATELET_DONORS_FOR_RECIPIENT
                : RBC_DONORS_FOR_RECIPIENT;
        return table.getOrDefault(recipientGroup.trim().toUpperCase(Locale.ROOT), List.of());
    }

    public static boolean isCompatible(String donorGroup, String recipientGroup, String component) {
        return compatibleDonorGroups(recipientGroup, component).contains(donorGroup);
    }

    public static String compatibilityReason(String donorGroup, String recipientGroup, String component) {
        if (donorGroup == null || recipientGroup == null) {
            return "";
        }
        if (donorGroup.equals(recipientGroup)) {
            return "Exact blood group match";
        }
        String normComponent = normalizeComponent(component);
        if ("platelets".equals(normComponent)) {
            if ("AB-".equals(donorGroup)) {
                return "AB- is a universal Rh-negative platelet donor";
            }
            if ("AB+".equals(donorGroup)) {
                return "AB+ platelets carry no A/B plasma antibodies, safe for " + recipientGroup;
            }
            return donorGroup + " platelets are ABO-compatible for " + recipientGroup + " recipients";
        }
        if ("O-".equals(donorGroup)) {
            return "O- is a universal red cell donor";
        }
        if ("O+".equals(donorGroup)) {
            return "O+ red cells are compatible with Rh+ " + recipientGroup + " recipients";
        }
        return donorGroup + " red cells are compatible with " + recipientGroup + " recipients";
    }

    public static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }

    public static int estimateTravelMinutes(double straightLineKm) {
        return estimateTravelMinutes(straightLineKm, LocalTime.now().getHour());
    }

    public static int estimateTravelMinutes(double straightLineKm, int hourOfDay) {
        double roadKm = straightLineKm * URBAN_ROAD_DETOUR_FACTOR;
        boolean peakHour = (hourOfDay >= 8 && hourOfDay <= 11) || (hourOfDay >= 17 && hourOfDay <= 21);
        double avgSpeedKmh = peakHour ? 20.0 : 28.0;
        int minutes = (int) Math.round((roadKm / avgSpeedKmh) * 60.0);
        return Math.max(3, minutes);
    }
}
