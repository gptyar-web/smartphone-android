package com.telefonhooshmand.app;

import android.content.Context;
import android.view.*;
import android.webkit.WebView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class NativeViewTest {
    @Test public void actualAndroidWebViewLoadsPrivateRoomAssetsAndHostBridge() throws Exception {
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{
                try{
                    Method open=MainActivity.class.getDeclaredMethod("openGroup");
                    open.setAccessible(true);open.invoke(a);
                }catch(Exception e){throw new AssertionError(e);}
            });
            AtomicReference<String> result=new AtomicReference<>("");
            for(int i=0;i<60&&!result.get().contains("ایجاد اتاق");i++){
                Thread.sleep(300);
                scenario.onActivity(a->{
                    ViewGroup content=a.findViewById(android.R.id.content);
                    WebView web=(WebView)content.getChildAt(0);
                    web.evaluateJavascript("document.body.innerText",result::set);
                });
            }
            assertTrue(result.get(),result.get().contains("ایجاد اتاق"));
            scenario.onActivity(MainActivity::exitGroup);
        }
    }
    @Test public void coldStartAndRecreationConcealLockedContent() throws Exception {
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        Context ctx=ApplicationProvider.getApplicationContext();
        DeviceVault vault=new DeviceVault(ctx);
        vault.replace("pin","638105");
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            for(int i=0;i<2;i++){
                scenario.onActivity(a->{
                    assertFalse(a.accessGranted());
                    assertEquals(View.INVISIBLE,a.findViewById(android.R.id.content).getVisibility());
                    assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
                });
                if(i==0)scenario.recreate();
            }
        }finally{vault.disable();}
    }
}
