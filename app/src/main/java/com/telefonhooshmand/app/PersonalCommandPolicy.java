package com.telefonhooshmand.app;

/** Local commands never supersede built-in, emergency or known server commands. */
final class PersonalCommandPolicy {
    private PersonalCommandPolicy() {}

    static boolean valid(String code, DialerInput.EmergencyDetector emergency) {
        if (code == null || !code.matches("[0-9*#]{1,12}") || !code.matches(".*[0-9].*")) return false;
        if ("1395".equals(code) || "86".equals(code) || code.matches("1(?:0[0-9]|1[0-9]|2[0-7])")) return false;
        // Reject decorated emergency/legacy codes too.
        String digits = code.replace("*", "").replace("#", "");
        return !emergency.isEmergency(digits)
                && !"1395".equals(digits) && !"86".equals(digits)
                && !digits.matches("1(?:0[0-9]|1[0-9]|2[0-7])");
    }

    static boolean mayUseLocal(String code, DialerInput.EmergencyDetector emergency,
                               boolean knownRemote, boolean localExists) {
        return localExists && !knownRemote && valid(code, emergency);
    }
}
