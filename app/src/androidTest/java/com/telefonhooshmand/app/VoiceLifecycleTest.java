package com.telefonhooshmand.app;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

/** Offline lifecycle test: no room is created and no real microphone is opened. */
@RunWith(AndroidJUnit4.class)
public class VoiceLifecycleTest {
    private static class Listener implements VoiceRoomClient.Listener {
        final AtomicInteger errors = new AtomicInteger();
        final AtomicInteger ended = new AtomicInteger();
        @Override public void onRoomCreated(String code) {}
        @Override public void onRoomJoined() {}
        @Override public void onPeerReady() {}
        @Override public void onCallConnected() {}
        @Override public void onStatus(String message) {}
        @Override public void onMicChanged(boolean enabled) {}
        @Override public void onError(String message) { errors.incrementAndGet(); }
        @Override public void onEnded() { ended.incrementAndGet(); }
    }

    private static void invoke(VoiceRoomClient client, String method, Class<?>[] types, Object... args) {
        try {
            Method m = VoiceRoomClient.class.getDeclaredMethod(method, types);
            m.setAccessible(true);
            m.invoke(client, args);
        } catch (Exception e) { throw new AssertionError(e); }
    }

    @Test public void terminalSignalingFailureEndsOnceAndRejectsLateMicrophoneChanges() {
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        Context ctx = ApplicationProvider.getApplicationContext();
        Listener listener = new Listener();
        VoiceRoomClient client = new VoiceRoomClient(ctx, listener);
        android.app.Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> {
            client.setMicEnabled(true);
            assertTrue(client.isMicEnabled());
            invoke(client,"failSignaling",new Class<?>[]{String.class},"synthetic failure");
            invoke(client,"failSignaling",new Class<?>[]{String.class},"duplicate failure");
        });
        instrumentation.waitForIdleSync();
        instrumentation.runOnMainSync(() -> {
            assertFalse(client.isMicEnabled());
            assertEquals(1,listener.errors.get());
            assertEquals(1,listener.ended.get());
            client.setMicEnabled(true);
            client.leave();
            assertFalse(client.isMicEnabled());
            assertEquals(1,listener.ended.get());
        });
    }

    @Test public void remoteTerminationEndsOnce() {
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        Context ctx = ApplicationProvider.getApplicationContext();
        Listener listener = new Listener();
        VoiceRoomClient client = new VoiceRoomClient(ctx, listener);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            client.setMicEnabled(true);
            invoke(client,"endFromRemote",new Class<?>[0]);
            invoke(client,"endFromRemote",new Class<?>[0]);
            client.setMicEnabled(true);
            assertFalse(client.isMicEnabled());
            assertEquals(1,listener.ended.get());
            assertEquals(0,listener.errors.get());
        });
    }
    private static void setField(VoiceRoomClient client, String name, Object value) {
        try {
            java.lang.reflect.Field field = VoiceRoomClient.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(client,value);
        } catch (Exception e) { throw new AssertionError(e); }
    }

    private static Object field(VoiceRoomClient client,String name) {
        try {
            java.lang.reflect.Field f = VoiceRoomClient.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(client);
        } catch (Exception e) { throw new AssertionError(e); }
    }

    @Test public void privateNegotiationNeverDowngradesToPublicSocket() throws Exception {
        assertTrue(BuildConfig.TH_OFFLINE_TEST);
        Context ctx = ApplicationProvider.getApplicationContext();
        Listener listener = new Listener();
        VoiceRoomClient client = new VoiceRoomClient(ctx, listener);
        org.json.JSONObject privateResponse = new org.json.JSONObject("{\"mode\":\"private\",\"signals\":[]}");
        org.json.JSONObject legacyResponse = new org.json.JSONObject("{\"mode\":\"legacy\",\"signals\":[]}");
        android.app.Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> {
            setField(client,"host",true);
            setField(client,"privatePolling",true);
            invoke(client,"acceptPrivateSync",new Class<?>[]{org.json.JSONObject.class},privateResponse);
            assertEquals(Boolean.TRUE,field(client,"privateMode"));
            assertEquals(Boolean.TRUE,field(client,"channelJoined"));
            assertNull(field(client,"socket"));
            invoke(client,"acceptPrivateSync",new Class<?>[]{org.json.JSONObject.class},legacyResponse);
        });
        instrumentation.waitForIdleSync();
        instrumentation.runOnMainSync(() -> {
            assertEquals(Boolean.TRUE,field(client,"closed"));
            assertNull(field(client,"socket"));
            assertEquals(Boolean.FALSE,field(client,"channelJoined"));
            assertEquals(1,listener.errors.get());
            assertEquals(1,listener.ended.get());
        });
    }

}
