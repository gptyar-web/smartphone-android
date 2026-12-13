package com.telefonhooshmand.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class PersonalCommandPolicyTest {
    private final DialerInput.EmergencyDetector emergency = n -> "112".equals(n) || "911".equals(n);

    @Test public void rejectsReservedAndEmergencyCodes() {
        for (String code : new String[]{"1395","86","110","101","127","911","*911","#112#","*1395","*86","abc","","*#","1234567890123"}) {
            assertFalse(code, PersonalCommandPolicy.valid(code, emergency));
        }
    }

    @Test public void permitsOnlyFreeExistingLocalCommands() {
        assertTrue(PersonalCommandPolicy.valid("2345", emergency));
        assertTrue(PersonalCommandPolicy.valid("*2345#", emergency));
        assertTrue(PersonalCommandPolicy.mayUseLocal("2345", emergency, false, true));
        assertFalse(PersonalCommandPolicy.mayUseLocal("2345", emergency, true, true));
        assertFalse(PersonalCommandPolicy.mayUseLocal("2345", emergency, false, false));
        assertFalse(PersonalCommandPolicy.mayUseLocal("911", emergency, false, true));
    }
}
