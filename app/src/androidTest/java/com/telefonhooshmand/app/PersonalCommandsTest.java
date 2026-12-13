package com.telefonhooshmand.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.lang.reflect.Method;
import static org.junit.Assert.*;

/** Exercises Android storage and screen rendering; does not launch a third-party app or picker. */
@RunWith(AndroidJUnit4.class)
public class PersonalCommandsTest {
    private static Object invoke(MainActivity a, String name, Class<?>[] types, Object... args) {
        try {
            Method m = MainActivity.class.getDeclaredMethod(name, types);
            m.setAccessible(true);
            return m.invoke(a, args);
        } catch (Exception e) { throw new AssertionError(e); }
    }

    private boolean save(MainActivity a, String code, String oldCode) {
        return (Boolean) invoke(a, "savePersonalCommand",
            new Class<?>[]{String.class,String.class,String.class,String.class,String.class},
            code, oldCode, "app", "com.example.synthetic", "آزمون");
    }

    private JSONObject entries(MainActivity a) {
        return (JSONObject) invoke(a, "personalCommands", new Class<?>[0]);
    }

    private boolean containsText(View view, String prefix) {
        if (view instanceof TextView && ((TextView) view).getText().toString().startsWith(prefix)) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i=0; i<group.getChildCount(); i++)
                if (containsText(group.getChildAt(i),prefix)) return true;
        }
        return false;
    }

    @Test public void localRegistryPersistsAndRejectsConflicts() {
        assertTrue("Never use production for this test", BuildConfig.TH_OFFLINE_TEST);
        Context ctx = ApplicationProvider.getApplicationContext();
        SharedPreferences prefs = ctx.getSharedPreferences("telefon_hooshmand", Context.MODE_PRIVATE);
        prefs.edit().remove("personal_commands_v1").remove("personal_remote_reserved_v1").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                assertTrue(containsText(a.findViewById(android.R.id.content), "ساعت ایران:"));
                assertTrue(save(a,"234567",null));
                assertFalse(save(a,"234567",null));
                assertFalse(save(a,"1395",null));
                assertTrue(save(a,"234568","234567"));
                assertFalse(entries(a).has("234567"));
                assertTrue(entries(a).has("234568"));
                try {
                    JSONArray rows = new JSONArray();
                    JSONObject row = new JSONObject();
                    row.put("code","234569"); row.put("is_active",true);
                    rows.put(row);
                    rows.put(new JSONObject().put("code","234570").put("is_active",false));
                    invoke(a,"rememberRemoteReservations",new Class<?>[]{JSONArray.class},rows);
                } catch (Exception e) { throw new AssertionError(e); }
                assertFalse(save(a,"234569",null));
                assertFalse(save(a,"234570",null));
            });
            scenario.recreate();
            scenario.onActivity(a -> {
                assertTrue(entries(a).has("234568"));
                assertFalse(save(a,"234569",null));
                assertFalse(save(a,"234570",null));
                invoke(a,"showPersonalCommands",new Class<?>[0]);
                assertTrue(containsText(a.findViewById(android.R.id.content),"افزودن کد برنامه"));
                assertTrue(containsText(a.findViewById(android.R.id.content),"افزودن کد فایل"));
                invoke(a,"deletePersonalCommand",new Class<?>[]{String.class},"234568");
                assertFalse(entries(a).has("234568"));
            });
        } finally {
            prefs.edit().remove("personal_commands_v1").remove("personal_remote_reserved_v1").commit();
        }
    }
}
