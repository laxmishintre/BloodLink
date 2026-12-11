package com.bloodlink.web.util;

import com.bloodlink.web.model.Donor;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Input validation matching frontend field error keys.
 */
public final class ValidationUtil {
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[0-9+\\- ]{7,15}$");

    private ValidationUtil() {
    }

    public static Map<String, String> validateDonorFields(
            String name,
            String email,
            String phone,
            String password,
            String bloodGroup,
            String city,
            boolean isNew
    ) {
        Map<String, String> errors = new LinkedHashMap<>();

        String cleanName = trimToEmpty(name);
        if (cleanName.isEmpty()) {
            errors.put("name", "Name is required");
        } else if (cleanName.length() > 100) {
            errors.put("name", "Name must be 100 characters or fewer");
        }

        if (isNew) {
            String cleanEmail = trimToEmpty(email);
            if (!EMAIL_PATTERN.matcher(cleanEmail).matches() || cleanEmail.length() > 150) {
                errors.put("email", "Enter a valid email address");
            }
        }

        String cleanPhone = trimToEmpty(phone);
        if (!PHONE_PATTERN.matcher(cleanPhone).matches()) {
            errors.put("phone", "Enter a valid phone number");
        }

        if (isNew) {
            String rawPassword = password == null ? "" : password;
            if (rawPassword.length() < 6) {
                errors.put("password", "Password must be at least 6 characters");
            } else if (rawPassword.length() > 128) {
                errors.put("password", "Password must be 128 characters or fewer");
            }
        }

        if (bloodGroup == null || !Donor.BLOOD_GROUPS.contains(bloodGroup)) {
            errors.put("bloodGroup", "Select a blood group");
        }

        String cleanCity = trimToEmpty(city);
        if (cleanCity.isEmpty()) {
            errors.put("city", "City is required");
        } else if (cleanCity.length() > 100) {
            errors.put("city", "City must be 100 characters or fewer");
        }

        return errors;
    }

    public static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
