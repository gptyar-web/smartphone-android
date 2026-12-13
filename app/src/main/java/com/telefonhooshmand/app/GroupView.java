package com.telefonhooshmand.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.util.Base64;
import android.webkit.*;
import org.json.JSONObject;
import java.io.*;
import java.util.concurrent.*;

final class GroupView {
    private static final String ORIGIN="https://telefon.invalid", PAGE=ORIGIN+"/index.html";
    private static final int MIC=4850, OPEN=4851, SAVE=4852;
    private final MainActivity a;
    private final DeviceVault vault;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    final WebView web;
    private PermissionRequest mic;
    private ValueCallback<Uri[]> files;
    private byte[] content;
    private int saveId;
    private boolean closed;
    private long liveUntil;
    boolean live(){return !closed&&android.os.SystemClock.elapsedRealtime()<liveUntil;}
    GroupView(MainActivity a,DeviceVault vault){
        this.a=a;this.vault=vault;
        web=new WebView(a);
        WebSettings settings=web.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setJavaScriptEnabled(true);
        settings.setGeolocationEnabled(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setSaveEnabled(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,String url){return true;}
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest request){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest req){
                Uri uri=req.getUrl();
                String address=uri.toString();
                if(!BuildConfig.TH_OFFLINE_TEST && "https://efibfevyiepkwpnobaro.supabase.co/functions/v1/th-groups".equals(address))return null;
                if(address.startsWith(ORIGIN+"/")){
                    String name=address.substring(ORIGIN.length()+1);
                    if(name.matches("index[.]html|app[.]css|(app|core|media|rooms)[.]js|fonts/Vazirmatn-(Regular|Bold)[.]ttf")){
                        String mime=name.endsWith(".js")?"text/javascript":name.endsWith(".css")?"text/css":name.endsWith(".ttf")?"font/ttf":"text/html";
                        try{return new WebResourceResponse(mime,"UTF-8",a.getAssets().open(name));}catch(IOException ignored){}
                    }
                }
                return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onPermissionRequest(PermissionRequest p){
                if(!allowed()||!ORIGIN.equals(p.getOrigin().toString().replaceFirst("/$",""))||mic!=null||
                    p.getResources().length!=1||!PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(p.getResources()[0])){p.deny();return;}
                mic=p;
                if(a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)permission(MIC,true);
                else a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC);
            }
            @Override public void onPermissionRequestCanceled(PermissionRequest p){if(mic==p)mic=null;}
            @Override public boolean onShowFileChooser(WebView w,ValueCallback<Uri[]> cb,FileChooserParams params){
                if(!allowed()||files!=null)return false;
                files=cb;
                try{a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),OPEN);return true;}
                catch(RuntimeException e){files=null;return false;}
            }
        });
        web.addJavascriptInterface(new Bridge(),"THNative");
        web.loadUrl(PAGE);
    }
    private boolean allowed(){return !closed&&PAGE.equals(web.getUrl())&&a.accessGranted();}
    void permission(int code,boolean granted){
        if(code!=MIC||mic==null)return;
        if(granted&&allowed())mic.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});else mic.deny();
        mic=null;
    }
    void result(int request,int result,Intent data){
        Uri uri=result==android.app.Activity.RESULT_OK&&data!=null?data.getData():null;
        if(uri!=null&&!"content".equals(uri.getScheme()))uri=null;
        if(request==OPEN&&files!=null){
            files.onReceiveValue(uri==null?null:new Uri[]{uri});files=null;
        }
        if(request==SAVE&&content!=null){
            final int id=saveId;final byte[] copy=content;content=null;final Uri output=uri;
            if(output==null){reply(id,false,null);return;}
            io.execute(()->{
                try(OutputStream out=a.getContentResolver().openOutputStream(output,"wt")){
                    if(out==null)throw new IOException();
                    out.write(copy);out.flush();reply(id,true,null);
                }catch(Exception e){reply(id,null,"ذخیره فایل ناموفق بود.");}
            });
        }
    }
    private void reply(int id,Object value,String error){
        a.runOnUiThread(()->{
            if(closed||!PAGE.equals(web.getUrl()))return;
            try{
                JSONObject message=new JSONObject().put("id",id).put("value",value).put("error",error);
                web.evaluateJavascript("window.THReply("+message.toString()+")",null);
            }catch(Exception ignored){}
        });
    }
    private final class Bridge {
        @JavascriptInterface public void send(String raw){
            if(raw==null||raw.length()>4400000)return;
            try{
                JSONObject b=new JSONObject(raw);int id=b.getInt("id");
                String op=b.getString("op"),value=b.optString("value","");
                a.runOnUiThread(()->{
                    if(closed||!PAGE.equals(web.getUrl()))return;
                    if("call".equals(op)){
                        liveUntil="live".equals(value)&&(live()||allowed())?android.os.SystemClock.elapsedRealtime()+16000L:0;
                        a.callChanged();reply(id,true,null);return;
                    }
                    if(!allowed()){reply(id,null,"برنامه قفل است.");return;}
                    if("exit".equals(op)){a.exitGroup();return;}
                    if("saveFile".equals(op)){
                        String name=b.optString("code");
                        if(content!=null||!name.matches("(?i)[\\p{L}\\d _.-]{1,120}\\.(txt|png|jpe?g|pdf|mp3|mp4|ogg)")){reply(id,false,null);return;}
                        try{
                            content=Base64.decode(value,Base64.NO_WRAP);saveId=id;
                            a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name),SAVE);
                        }catch(Exception e){content=null;reply(id,false,null);}
                        return;
                    }
                    io.execute(()->{
                        try{
                            if("boot".equals(op))reply(id,new JSONObject().put("session",vault.read("membership")),null);
                            else if("membership".equals(op)&&value.length()<=65536){
                                vault.save("membership",value);reply(id,true,null);
                            }else reply(id,null,"فرمان مجاز نیست.");
                        }catch(Exception e){reply(id,null,"دسترسی امن به عضویت انجام نشد.");}
                    });
                });
            }catch(Exception ignored){}
        }
    }
    void destroy(){
        closed=true;io.shutdown();
        if(files!=null)files.onReceiveValue(null);
        if(mic!=null)mic.deny();
        web.removeJavascriptInterface("THNative");
        web.destroy();
    }
}
