package com.telefonhooshmand.app;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.telefonhooshmand.app.storage.BackupStore;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class BackupStoreTest {
    @Test public void exportAndRestoreDoNotIncludeCredentialsOrLock() throws Exception {
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        Context context=ApplicationProvider.getApplicationContext();
        SharedPreferences prefs=context.getSharedPreferences("isolated_backup_test",Context.MODE_PRIVATE);
        prefs.edit().clear().putString("support_token","test-identity").putBoolean("biometric_lock",true).putInt("key_size",70).commit();
        try{
            JSONObject backup=BackupStore.exportSettings(prefs);
            assertFalse(backup.has("support_token"));
            assertFalse(backup.has("biometric_lock"));
            backup.put("support_token","invalid-new-token").put("biometric_lock",false).put("key_size",80);
            restore(prefs,backup);
            assertEquals("test-identity",prefs.getString("support_token",""));
            assertTrue(prefs.getBoolean("biometric_lock",false));
            assertEquals(80,prefs.getInt("key_size",0));
            backup.put("key_size",1000).put("light_theme",true);
            try{restore(prefs,backup);fail("invalid value accepted");}catch(IllegalArgumentException expected){}
            assertEquals(80,prefs.getInt("key_size",0));
            assertFalse(prefs.getBoolean("light_theme",false));
        }finally{prefs.edit().clear().commit();}
    }
    private void restore(SharedPreferences prefs,JSONObject backup) throws Exception {
        BackupStore.restore(prefs,new ByteArrayInputStream(backup.toString().getBytes(StandardCharsets.UTF_8)));
    }
}
