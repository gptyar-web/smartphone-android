package com.telefonhooshmand.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import java.io.InputStream;

/** Installed only in the isolated test package. Never read arbitrary content. */
public class CommandFixtureActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        TextView view=new TextView(this);
        view.setText("Command launcher ready");
        if(Intent.ACTION_VIEW.equals(getIntent().getAction())){
            view.setText("Missing fixture grant");
            android.net.Uri uri=getIntent().getData();
            if(uri!=null&&"content".equals(uri.getScheme())){
                try(InputStream input=getContentResolver().openInputStream(uri)){
                    byte[] sample="TH local read test".getBytes("UTF-8");
                    boolean matches=true;
                    for(byte b:sample)if(input.read()!=b){matches=false;break;}
                    if(matches&&input.read()==-1)view.setText("Document bytes verified");
                }catch(Exception ignored){}
            }
        }
        setContentView(view);
    }
    @Override public void onBackPressed(){finish();}
}
