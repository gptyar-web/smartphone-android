package com.telefonhooshmand.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;

/** Keystore-backed files are deliberately excluded from settings export. */
final class DeviceVault {
    private static final String ALIAS="th.local.v1";
    private final SharedPreferences store;
    DeviceVault(Context ctx){store=ctx.getSharedPreferences("th_private_v1",Context.MODE_PRIVATE);}
    private static synchronized SecretKey key() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return kg.generateKey();
    }
    private static String enc(byte[] data){return Base64.encodeToString(data,Base64.NO_WRAP);}
    private static byte[] dec(String text){return Base64.decode(text,Base64.NO_WRAP);}
    synchronized String read(String name) throws Exception {
        String record=store.getString(name,null);
        if(record==null)return "";
        String[] parts=record.split(":");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,dec(parts[0])));
        c.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        return new String(c.doFinal(dec(parts[1])),StandardCharsets.UTF_8);
    }
    synchronized void save(String name,String value) throws Exception {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key());c.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        String record=enc(c.getIV())+":"+enc(c.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        if(!store.edit().putString(name,record).commit())throw new GeneralSecurityException();
    }
    boolean enabled(){return store.contains("gate");}
    static boolean valid(String type,String value){
        if("pin".equals(type))return value.matches("[0-9]{6,12}");
        if("password".equals(type))return value.length()>=8&&value.length()<=128;
        if(!"pattern".equals(type)||!value.matches("[1-9]{4,9}"))return false;
        for(int i=0;i<value.length();i++)if(value.indexOf(value.charAt(i))!=i)return false;
        return true;
    }
    String type()throws Exception{return new JSONObject(read("gate")).getString("type");}
    private byte[] derive(String value,JSONObject obj)throws Exception{
        boolean modern=obj.getBoolean("sha256");
        String digest=enc(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        PBEKeySpec spec=new PBEKeySpec(digest.toCharArray(),dec(obj.getString("salt")),modern?600000:1300000,256);
        try{return SecretKeyFactory.getInstance(modern?"PBKDF2WithHmacSHA256":"PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();}
        finally{spec.clearPassword();}
    }
    synchronized void replace(String type,String value)throws Exception{
        if(!valid(type,value))throw new IllegalArgumentException();
        byte[] salt=new byte[32];new SecureRandom().nextBytes(salt);
        JSONObject obj=new JSONObject().put("type",type).put("salt",enc(salt))
            .put("sha256",android.os.Build.VERSION.SDK_INT>=26);
        save("gate",obj.put("verifier",enc(derive(value,obj))).toString());
    }
    synchronized boolean verify(String value)throws Exception{
        JSONObject obj=new JSONObject(read("gate"));
        if(obj.optLong("until")>System.currentTimeMillis())return false;
        boolean ok=MessageDigest.isEqual(dec(obj.getString("verifier")),derive(value,obj));
        int fails=ok?0:Math.min(12,obj.optInt("fails")+1);
        obj.put("fails",fails).put("until",fails<5?0:System.currentTimeMillis()+(30000L<<(fails-5)));
        save("gate",obj.toString());return ok;
    }
    synchronized void disable()throws Exception{
        if(!store.edit().remove("gate").commit())throw new GeneralSecurityException();
    }
}
