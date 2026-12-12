package com.telefonhooshmand.app;

/** Pure input rules; Android provides the country/SIM-specific emergency detector. */
final class DialerInput {
    private DialerInput() {}
    interface EmergencyDetector { boolean isEmergency(String number); }

    static String normalizeDigits(String input) {
        StringBuilder normalized = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= '\u06f0' && c <= '\u06f9') c = (char) ('0' + c - '\u06f0');
            else if (c >= '\u0660' && c <= '\u0669') c = (char) ('0' + c - '\u0660');
            normalized.append(c);
        }
        return normalized.toString();
    }

    static boolean appendKey(StringBuilder input, String rawKey) {
        String key = normalizeDigits(rawKey);
        if (!key.matches("[0-9*#+]") || ("+".equals(key) && input.length() != 0)) return false;
        input.append(key);
        return true;
    }

    static boolean shouldDialEmergency(String input, EmergencyDetector detector) {
        String number = normalizeDigits(input).trim();
        return !number.isEmpty() && detector.isEmergency(number);
    }

    static String commandCode(String input, EmergencyDetector detector) {
        String value = normalizeDigits(input).trim();
        if (value.matches("\\*[0-9]+") && detector.isEmergency(value.substring(1))) {
            value = value.substring(1);
        }
        return value;
    }
}
