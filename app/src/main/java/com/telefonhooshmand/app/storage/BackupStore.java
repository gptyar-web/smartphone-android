package com.telefonhooshmand.app.storage;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import com.telefonhooshmand.app.network.JsonApi;

/** Versioned, allowlisted portable settings. Security state never enters a backup. */
public final class BackupStore {
    private static final String[] BOOLEANS={"light_theme","vibration","key_sound","wifi_only","auto_updates","beta_channel","announcements_enabled"};
    private static final String[] INTS={"key_size","digit_style","background_style"};
    private static final String[] LISTS={"history","favorites"};
    private static final int MAX_BYTES=512*1024;
    private BackupStore(){}
    public static JSONObject exportSettings(SharedPreferences prefs) throws Exception {
        JSONObject b=new JSONObject();b.put("schema_version",1);
        for(String key:BOOLEANS)if(prefs.contains(key))b.put(key,prefs.getBoolean(key,false));
        for(String key:INTS)if(prefs.contains(key))b.put(key,prefs.getInt(key,0));
        for(String key:LISTS)if(prefs.contains(key))b.put(key,prefs.getString(key,"[]"));
        if(b.toString(2).getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw new IllegalArgumentException("backup too large");
        return b;
    }
    public static void restore(SharedPreferences prefs,InputStream in) throws Exception {
        JSONObject b=new JSONObject(new String(JsonApi.readBounded(in,MAX_BYTES),StandardCharsets.UTF_8));
        if(b.has("schema_version")&&(!(b.get("schema_version") instanceof Integer)||b.getInt("schema_version")!=1))
            throw new IllegalArgumentException("unsupported backup schema");
        SharedPreferences.Editor ed=prefs.edit();
        for(String k:BOOLEANS)if(b.has(k)){
            Object v=b.get(k);if(!(v instanceof Boolean))throw new IllegalArgumentException(k);
            ed.putBoolean(k,(Boolean)v);
        }
        for(String k:INTS)if(b.has(k)){
            Object v=b.get(k);if(!(v instanceof Integer))throw new IllegalArgumentException(k);
            int n=(Integer)v;
            if("key_size".equals(k)?(n<58||n>82):(n<0||n>2))throw new IllegalArgumentException(k);
            ed.putInt(k,n);
        }
        for(String k:LISTS)if(b.has(k)){
            Object v=b.get(k);if(!(v instanceof String))throw new IllegalArgumentException(k);
            JSONArray rows=new JSONArray((String)v);
            if(rows.length()>1000)throw new IllegalArgumentException(k);
            JSONArray clean=new JSONArray();
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i), item=new JSONObject();
                if("history".equals(k)){
                    if(!(row.opt("value") instanceof String)||!(row.opt("action") instanceof String)
                        ||!(row.opt("at") instanceof Number)||row.optString("value").length()>256
                        ||row.optString("action").length()>256)throw new IllegalArgumentException(k);
                    item.put("value",row.getString("value"));item.put("action",row.getString("action"));item.put("at",row.getLong("at"));
                }else{
                    if(!(row.opt("name") instanceof String)||!(row.opt("number") instanceof String)
                        ||row.optString("name").length()>512||row.optString("number").length()>256)throw new IllegalArgumentException(k);
                    item.put("name",row.getString("name"));item.put("number",row.getString("number"));
                }
                clean.put(item);
            }
            ed.putString(k,clean.toString());
        }
        // Only commit after every supported field passes validation.
        if(!ed.commit())throw new IllegalStateException("settings write failed");
    }
}
