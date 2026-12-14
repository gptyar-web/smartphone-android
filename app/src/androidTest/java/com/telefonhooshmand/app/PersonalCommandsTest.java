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

import android.content.ContentValues;
import android.provider.MediaStore;
import android.net.Uri;
import androidx.test.uiautomator.*;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.atomic.AtomicBoolean;

/** All external operations are restricted to the test APK and a disposable emulator file. */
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

    private void runEntry(MainActivity a,String code){
        assertEquals(true,invoke(a,"executePersonalCommand",new Class<?>[]{String.class},code));
    }
    @Test public void actualOfflineApplicationLaunch() throws Exception {
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        UiDevice device=UiDevice.getInstance(inst);
        String pkg=inst.getContext().getPackageName();
        try(ActivityScenario<MainActivity> app=ActivityScenario.launch(MainActivity.class)){
            app.onActivity(a->{
                assertFalse(a.getPackageName().equals(pkg));
                assertEquals(true,invoke(a,"savePersonalCommand",new Class<?>[]{String.class,String.class,String.class,String.class,String.class},
                    "553901",null,"app",pkg,"Offline test"));
                runEntry(a,"553901");
            });
            assertTrue("No launcher activity",device.wait(Until.hasObject(By.text("Command launcher ready")),12000));
            device.pressBack();
            assertTrue(device.wait(Until.hasObject(By.pkg(inst.getTargetContext().getPackageName()).depth(0)),10000));
            app.onActivity(a->invoke(a,"deletePersonalCommand",new Class<?>[]{String.class},"553901"));
        }
    }

    @Test public void pickOpenAndRevokeLocalFile() throws Exception {
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        UiDevice device=UiDevice.getInstance(inst);
        Context ctx=ApplicationProvider.getApplicationContext();
        ContentValues metadata=new ContentValues();
        String name="THOffline"+System.currentTimeMillis()+".txt";
        metadata.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        metadata.put(MediaStore.MediaColumns.MIME_TYPE,"text/plain");
        Uri row=ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,metadata);
        assertNotNull(row);
        try(ActivityScenario<MainActivity> app=ActivityScenario.launch(MainActivity.class)){
            try(java.io.OutputStream out=ctx.getContentResolver().openOutputStream(row)){
                out.write("TH local read test".getBytes("UTF-8"));
            }
            app.onActivity(a->invoke(a,"choosePersonalFile",new Class<?>[]{String.class,String.class},"553902",null));
            UiObject2 file=device.wait(Until.findObject(By.textContains("THOffline")),6000);
            if(file==null){
                UiObject2 drawer=device.wait(Until.findObject(By.descContains("Show roots")),3000);
                if(drawer==null)drawer=device.wait(Until.findObject(By.clazz("android.widget.ImageButton")),3000);
                if(drawer!=null)drawer.click();
                UiObject2 downloads=device.wait(Until.findObject(By.text("Downloads")),4000);
                if(downloads!=null)downloads.click();
                file=device.wait(Until.findObject(By.textContains("THOffline")),5000);
            }
            assertNotNull("Fixture not found in Android document picker",file);
            file.click();
            AtomicBoolean saved=new AtomicBoolean();
            for(int i=0;i<80&&!saved.get();i++){
                Thread.sleep(150);
                app.onActivity(a->saved.set(entries(a).has("553902")));
            }
            assertTrue("Document permission not persisted",saved.get());
            app.recreate();
            app.onActivity(a->runEntry(a,"553902"));
            if(!device.wait(Until.hasObject(By.text("Document bytes verified")),3500)){
                UiObject2 viewer=device.wait(Until.findObject(By.text("TH Document Check")),4000);
                if(viewer!=null)viewer.click();
                UiObject2 once=device.wait(Until.findObject(By.textContains("Just once")),2500);
                if(once!=null)once.click();
            }
            assertTrue("Document not received",device.wait(Until.hasObject(By.text("Document bytes verified")),10000));
            device.pressBack();
            assertTrue(device.wait(Until.hasObject(By.pkg(ctx.getPackageName()).depth(0)),10000));
            app.onActivity(a->{
                Uri document=Uri.parse(entries(a).optJSONObject("553902").optString("target"));
                a.getContentResolver().releasePersistableUriPermission(document,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                runEntry(a,"553902");
                invoke(a,"deletePersonalCommand",new Class<?>[]{String.class},"553902");
            });
            assertFalse(device.wait(Until.hasObject(By.text("Document bytes verified")),1000));
        } finally {ctx.getContentResolver().delete(row,null,null);}
    }
}
