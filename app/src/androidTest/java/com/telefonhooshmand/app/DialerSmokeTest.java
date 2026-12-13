package com.telefonhooshmand.app;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class DialerSmokeTest {
    private View find(View view,String text,boolean clickable){
        if(view instanceof TextView && text.contentEquals(((TextView)view).getText())
            &&(!clickable||view.isClickable()))return view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                View found=find(group.getChildAt(i),text,clickable);
                if(found!=null)return found;
            }
        }
        return null;
    }
    private void click(MainActivity a,String text){
        View view=find(a.findViewById(android.R.id.content),text,true);
        assertNotNull(text,view);
        assertTrue(view.performClick());
    }
    @Test public void initialDialerEmergencyDigitsAndClear(){
        assertTrue("Never run against production",BuildConfig.TH_OFFLINE_TEST);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{
                View root=a.findViewById(android.R.id.content);
                assertNotNull(find(root,"تلفن هوشمند",false));
                assertNotNull(find(root,"تماس عادی",true));
                assertNotNull(find(root,"اجرای فرمان",true));
                click(a,"1");click(a,"1");click(a,"2");
                assertNotNull(find(root,"۱۱۲",false));
                assertNotNull(find(root,"تماس عادی",true));
                click(a,"پاک‌کردن");
                assertNull(find(root,"۱۱۲",false));
            });
        }
    }
    @Test public void longPressPlusAndBackspace(){
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{
                View root=a.findViewById(android.R.id.content);
                View zero=find(root,"0",true);
                assertNotNull(zero);assertTrue(zero.performLongClick());
                click(a,"4");click(a,"9");
                assertNotNull(find(root,"+۴۹",false));
                click(a,"⌫");
                assertNotNull(find(root,"+۴",false));
                click(a,"پاک‌کردن");
            });
        }
    }
}
