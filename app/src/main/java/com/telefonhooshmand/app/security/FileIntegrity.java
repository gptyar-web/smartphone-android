package com.telefonhooshmand.app.security;
import java.io.*;
import java.security.MessageDigest;
import java.util.Locale;
public final class FileIntegrity {
    private FileIntegrity(){}
    public static String sha256(File file) throws Exception {
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){
            byte[] b=new byte[16384];int n;
            while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");md.update(b,0,n);}
        }
        StringBuilder s=new StringBuilder();for(byte b:md.digest())s.append(String.format(Locale.US,"%02x",b));return s.toString();
    }
}
