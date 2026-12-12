package com.telefonhooshmand.app;

import com.telefonhooshmand.app.updates.ReleasePolicy;
import com.telefonhooshmand.app.security.FileIntegrity;
import com.telefonhooshmand.app.network.JsonApi;
import com.telefonhooshmand.app.utils.ActivityWorkers;
import java.util.Arrays;
import java.io.*;
import java.util.concurrent.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArchitectureTest {
    private ReleasePolicy.Candidate<String> release(String channel,int code,int min,int rollout){
        return new ReleasePolicy.Candidate<>(channel+code,channel,code,min,rollout);
    }
    @Test public void stableNeverSelectsBetaAndUsesNewest() {
        assertEquals("stable222",ReleasePolicy.choose(Arrays.asList(release("stable",220,1,100),release("beta",230,1,100),release("stable",222,1,100)),false,219,0));
    }
    @Test public void betaFallbackAndRolloutBoundary() {
        assertEquals("stable220",ReleasePolicy.choose(Arrays.asList(release("beta",230,1,20),release("stable",220,1,100)),true,219,20));
        assertEquals("beta230",ReleasePolicy.choose(Arrays.asList(release("beta",230,1,20),release("stable",220,1,100)),true,219,19));
    }
    @Test public void minimumVersionOverridesRolloutButNoDowngrade() {
        assertEquals("stable230",ReleasePolicy.choose(Arrays.asList(release("stable",230,220,0)),false,219,99));
        assertNull(ReleasePolicy.choose(Arrays.asList(release("stable",219,1,100),release("stable",240,300,100)),false,219,0));
    }
    @Test public void malformedReleaseRejected(){
        assertNull(ReleasePolicy.choose(Arrays.asList(release("stable",220,1,101),release("unknown",221,1,100)),false,219,0));
    }
    @Test public void knownDigestAndInvalidSha() throws Exception {
        File f=File.createTempFile("th-digest",".bin");
        try{
            try(FileOutputStream out=new FileOutputStream(f)){out.write(new byte[]{97,98,99});}
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",FileIntegrity.sha256(f));
            assertTrue(ReleasePolicy.validSha256(FileIntegrity.sha256(f)));
            assertFalse(ReleasePolicy.validSha256("abc"));
        }finally{f.delete();}
    }
    @Test public void readLimitAndCancellation() throws Exception {
        assertArrayEquals(new byte[]{1,2},JsonApi.readBounded(new ByteArrayInputStream(new byte[]{1,2}),2));
        try{JsonApi.readBounded(new ByteArrayInputStream(new byte[3]),2);fail("oversized");}catch(IOException expected){}
        Thread.currentThread().interrupt();
        try{JsonApi.readBounded(new ByteArrayInputStream(new byte[1]),2);fail("interrupted");}catch(InterruptedIOException expected){}finally{Thread.interrupted();}
    }
    @Test public void workerLifecycle() throws Exception {
        ActivityWorkers workers=new ActivityWorkers();
        CountDownLatch latch=new CountDownLatch(1);
        assertTrue(workers.submit(latch::countDown));
        assertTrue(latch.await(3,TimeUnit.SECONDS));
        workers.close();
        assertFalse(workers.submit(()->{}));
    }
}
