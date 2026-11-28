package org.donornexa.backend.validation;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Single source of truth for CNIC, mobile, and email regexes, canonical storage
 * normalization, and hyphenated display formatting.
 */
public final class InputPatterns {

    public static final String CNIC_INPUT_REGEX = "^(?:[0-9]{5}-[0-9]{7}-[0-9]|[0-9]{13})$";
    public static final String CNIC_CANONICAL_REGEX = "^[0-9]{13}$";
    public static final String CNIC_MESSAGE = "CNIC must match #####-#######-# or 13 digits";

    public static final String MOBILE_INPUT_REGEX = "^03[0-9]{2}-?[0-9]{7}$";
    public static final String MOBILE_CANONICAL_REGEX = "^03[0-9]{9}$";
    public static final String MOBILE_MESSAGE = "Mobile must match 03XX-XXXXXXX or 03XXXXXXXXX";

    public static final String EMAIL_REGEX = "^[A-Za-z0-9._%+-]+@(?:[A-Za-z0-9-]+\\.)+[A-Za-z]{2,}$";
    public static final String EMAIL_MESSAGE = "Email must be a valid email address";

    private static final Pattern CNIC_INPUT_PATTERN = Pattern.compile(CNIC_INPUT_REGEX);
    private static final Pattern CNIC_CANONICAL_PATTERN = Pattern.compile(CNIC_CANONICAL_REGEX);
    private static final Pattern MOBILE_INPUT_PATTERN = Pattern.compile(MOBILE_INPUT_REGEX);
    private static final Pattern MOBILE_CANONICAL_PATTERN = Pattern.compile(MOBILE_CANONICAL_REGEX);
    private static final Pattern EMAIL_PATTERN = Pattern.compile(EMAIL_REGEX);

    private InputPatterns() {
    }

    public static boolean isValidCnicInput(String raw) {
        return raw != null && CNIC_INPUT_PATTERN.matcher(raw.trim()).matches();
    }

    public static boolean isValidMobileInput(String raw) {
        return raw != null && MOBILE_INPUT_PATTERN.matcher(raw.trim()).matches();
    }

    public static boolean isValidEmailInput(String raw) {
        return raw != null && EMAIL_PATTERN.matcher(raw.trim()).matches();
    }

    /**
     * Validates CNIC shape before stripping hyphens so malformed inputs like
     * 35202-1234x567-1 or misplaced hyphens are rejected rather than repaired.
     */
    public static String normalizeCnic(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (!CNIC_INPUT_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException(CNIC_MESSAGE);
        }
        String canonical = trimmed.replace("-", "");
        if (!CNIC_CANONICAL_PATTERN.matcher(canonical).matches()) {
            throw new IllegalArgumentException(CNIC_MESSAGE);
        }
        return canonical;
    }

    /**
     * Validates mobile shape before stripping the hyphen and stores 03XXXXXXXXX.
     */
    public static String normalizeMobile(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (!MOBILE_INPUT_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException(MOBILE_MESSAGE);
        }
        String canonical = trimmed.replace("-", "");
        if (!MOBILE_CANONICAL_PATTERN.matcher(canonical).matches()) {
            throw new IllegalArgumentException(MOBILE_MESSAGE);
        }
        return canonical;
    }

    /**
     * Canonical email policy applied identically at registration and login.
     */
    public static String normalizeEmail(String raw) {
        return raw == null ? null : raw.trim().toLowerCase(Locale.ROOT);
    }

    public static String formatCnic(String canonical) {
        if (canonical == null || !CNIC_CANONICAL_PATTERN.matcher(canonical).matches()) {
            return canonical;
        }
        return canonical.substring(0, 5) + "-"
                + canonical.substring(5, 12) + "-"
                + canonical.substring(12);
    }

    public static String formatMobile(String canonical) {
        if (canonical == null || !MOBILE_CANONICAL_PATTERN.matcher(canonical).matches()) {
            return canonical;
        }
        return canonical.substring(0, 4) + "-" + canonical.substring(4);
    }
}
