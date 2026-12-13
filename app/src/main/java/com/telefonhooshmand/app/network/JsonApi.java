package com.telefonhooshmand.app.network;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Shared HTTP transport. Never forwards API credentials to redirected hosts. */
public final class JsonApi {
    private static final int MAX_RESPONSE = 16 * 1024 * 1024;
    private final String base, key;
    public JsonApi(String base, String key) { this.base=base; this.key=key; }
    public JSONArray getArray(String url) throws Exception {
        return new JSONArray(request(url,null));
    }
    public JSONObject post(String url, JSONObject body) throws Exception {
        return new JSONObject(request(url,body));
    }
    private String request(String address, JSONObject body) throws Exception {
        if (!address.startsWith(base+"/")) throw new IOException("Unexpected API origin");
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000); c.setReadTimeout(20000);
            c.setRequestMethod(body==null?"GET":"POST");
            c.setRequestProperty("apikey",key);
            c.setRequestProperty("Accept","application/json");
            if(body!=null){
                c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=utf-8");
                byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(bytes.length);
                try(OutputStream out=c.getOutputStream()){out.write(bytes);}
            }
            int status=c.getResponseCode();
            byte[] bytes=readBounded(status>=200&&status<300?c.getInputStream():c.getErrorStream(),MAX_RESPONSE);
            String raw=new String(bytes,StandardCharsets.UTF_8);
            if(status<200||status>=300){
                String code="HTTP "+status;
                try { String e=new JSONObject(raw).optString("error",""); if(e.matches("[a-zA-Z0-9_]{1,80}")) code=e; }catch(Exception ignored){}
                throw new IllegalStateException(code);
            }
            return raw;
        } finally { c.disconnect(); }
    }
    public static byte[] readBounded(InputStream input,int limit) throws IOException {
        if(input==null)throw new IOException("Missing response");
        try(InputStream in=input;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
                if(n>limit-out.size())throw new IOException("Response too large");
                out.write(buf,0,n);
            }
            return out.toByteArray();
        }
    }
}
