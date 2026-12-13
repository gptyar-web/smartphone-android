package com.telefonhooshmand.app;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class DeviceVaultTest {
    @Test public void deviceStorageVerificationChangeThrottleAndDisable() throws Exception {
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        Context c=ApplicationProvider.getApplicationContext();
        DeviceVault v=new DeviceVault(c);
        try{
            v.save("membership","synthetic membership");
            v.replace("pin","264831");
            assertTrue(new DeviceVault(c).verify("264831"));
            assertFalse(v.verify("111111"));
            assertFalse(DeviceVault.valid("pattern","1111"));
            v.replace("pattern","13578");
            assertFalse(v.verify("264831"));
            assertTrue(v.verify("13578"));
            v.replace("password","synthetic-password");
            assertTrue(v.verify("synthetic-password"));
            String record=c.getSharedPreferences("th_private_v1",0).getAll().toString();
            assertFalse(record.contains("synthetic"));
            assertEquals("synthetic membership",new DeviceVault(c).read("membership"));
            for(int i=0;i<5;i++)assertFalse(v.verify("incorrect"));
            assertFalse(new DeviceVault(c).verify("synthetic-password"));
            v.disable();assertFalse(v.enabled());
        }finally{c.getSharedPreferences("th_private_v1",0).edit().clear().commit();}
    }
}
