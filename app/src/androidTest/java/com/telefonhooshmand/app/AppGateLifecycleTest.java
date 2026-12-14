package com.telefonhooshmand.app;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AppGateLifecycleTest {
    private static Object get(Object target,String name) {
        try {
            Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);
        } catch(Exception e) {throw new AssertionError(e);}
    }
    private static void set(Object target,String name,Object value) {
        try {
            Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);f.set(target,value);
        } catch(Exception e) {throw new AssertionError(e);}
    }
    private static void call(Object target,String name) {
        try {
            Method m=target.getClass().getDeclaredMethod(name);m.setAccessible(true);m.invoke(target);
        } catch(Exception e) {throw new AssertionError(e);}
    }
    private static EditText findInput(View view) {
        if(view instanceof EditText)return (EditText)view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                EditText child=findInput(group.getChildAt(i));if(child!=null)return child;
            }
        }
        return null;
    }
    private static void enterPin(ActivityScenario<MainActivity> scenario,String pin) {
        scenario.onActivity(a->{
            AlertDialog dialog=(AlertDialog)get(get(a,"gate"),"dialog");
            assertNotNull(dialog);assertTrue(dialog.isShowing());
            EditText input=findInput(dialog.getWindow().getDecorView());
            assertNotNull(input);
            input.setText(pin);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        });
    }
    private static void awaitState(ActivityScenario<MainActivity> scenario,boolean unlocked) throws Exception {
        long end=android.os.SystemClock.elapsedRealtime()+20000;
        AtomicBoolean matches=new AtomicBoolean();
        do {
            scenario.onActivity(a->{
                View content=a.findViewById(android.R.id.content);
                matches.set(a.accessGranted()==unlocked &&
                    content.getVisibility()==(unlocked?View.VISIBLE:View.INVISIBLE));
            });
            if(matches.get())return;
            Thread.sleep(100);
        } while(android.os.SystemClock.elapsedRealtime()<end);
        fail("Expected access state "+unlocked);
    }
    @Test public void actualPinDialogLocksOnReturnExceptEstablishedCall() throws Exception {
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        Context context=ApplicationProvider.getApplicationContext();
        android.content.SharedPreferences prefs=context.getSharedPreferences("telefon_hooshmand",0);
        prefs.edit().remove("biometric_lock").commit();
        DeviceVault vault=new DeviceVault(context);
        vault.replace("pin","264831");
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            awaitState(scenario,false);
            enterPin(scenario,"264831");
            awaitState(scenario,true);
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            awaitState(scenario,false);
            enterPin(scenario,"264831");
            awaitState(scenario,true);
            // An unconnected room does not grant an exemption. Synthetic state
            // exercises the UI lifecycle without claiming real audio.
            scenario.onActivity(a->call(a,"initVoiceRoomClient"));
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            awaitState(scenario,false);
            enterPin(scenario,"264831");
            awaitState(scenario,true);
            scenario.onActivity(a->set(get(a,"voiceRoomClient"),"callConnected",true));
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            awaitState(scenario,true);
            scenario.onActivity(a->{
                set(get(a,"voiceRoomClient"),"callConnected",false);
                call(a,"callChanged");
            });
            awaitState(scenario,false);
        } finally {
            vault.disable();
            prefs.edit().remove("biometric_lock").commit();
        }
    }

    private static void evaluate(ActivityScenario<MainActivity> app,String script,String expected)throws Exception {
        java.util.concurrent.atomic.AtomicReference<String> result=new java.util.concurrent.atomic.AtomicReference<>("");
        for(int i=0;i<120;i++){
            app.onActivity(a->((GroupView)get(a,"group")).web.evaluateJavascript(script,result::set));
            if(expected==null)return;
            Thread.sleep(200);
            String current=result.get();
            if(current!=null&&current.contains(expected))return;
            if(current!=null&&current.contains("error "))fail(current);
        }
        fail("Missing "+expected+", last state "+result.get());
    }
    @Test public void actualRtpAllowsReturnThenEndingCallRequiresPin() throws Exception {
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        Context ctx=ApplicationProvider.getApplicationContext();
        Context tests=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getContext();
        String script;
        try(java.util.Scanner stream=new java.util.Scanner(tests.getAssets().open("loopback.js"),"UTF-8")){
            script=stream.useDelimiter("\\A").next();
        }
        DeviceVault vault=new DeviceVault(ctx);
        vault.replace("pin","638105");
        try(ActivityScenario<MainActivity> app=ActivityScenario.launch(MainActivity.class)){
            awaitState(app,false);
            enterPin(app,"638105");
            awaitState(app,true);
            app.onActivity(a->call(a,"openGroup"));
            evaluate(app,"document.body.innerText","ایجاد اتاق");
            app.onActivity(a->assertFalse(((GroupView)get(a,"group")).live()));
            evaluate(app,script,null);
            evaluate(app,"window.loopResult","live");
            app.onActivity(a->assertTrue(((GroupView)get(a,"group")).live()));
            app.moveToState(Lifecycle.State.CREATED);
            app.moveToState(Lifecycle.State.RESUMED);
            awaitState(app,true);
            evaluate(app,"window.endLoop()",null);
            awaitState(app,false);
            app.onActivity(a->{
                assertFalse(((GroupView)get(a,"group")).live());
                assertTrue(((AlertDialog)get(get(a,"gate"),"dialog")).isShowing());
            });
        }finally{vault.disable();}
    }
}
