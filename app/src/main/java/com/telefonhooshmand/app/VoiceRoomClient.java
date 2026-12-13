package com.telefonhooshmand.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

import org.json.JSONArray;
import org.json.JSONObject;
import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class VoiceRoomClient {
    private static final String SUPABASE_URL = BuildConfig.TH_OFFLINE_TEST ? "https://127.0.0.1:1" : "https://efibfevyiepkwpnobaro.supabase.co";
    private static final String SUPABASE_KEY = "sb_publishable_zbEGYX6DGhjFRQf6FWiIWQ_IdYj84nW";
    private static final String FUNCTION_URL = SUPABASE_URL + "/functions/v1/th-voice-room";
    private static final String REALTIME_URL = BuildConfig.TH_OFFLINE_TEST ? "wss://127.0.0.1:1/realtime/v1/websocket" : "wss://efibfevyiepkwpnobaro.supabase.co/realtime/v1/websocket";
    private static boolean factoryInitialized;

    public interface Listener {
        void onRoomCreated(String code);
        void onRoomJoined();
        void onPeerReady();
        void onCallConnected();
        void onStatus(String message);
        void onMicChanged(boolean enabled);
        void onError(String message);
        void onEnded();
    }

    private final Context appContext;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService API_EXECUTOR = Executors.newFixedThreadPool(3);
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build();

    private volatile WebSocket socket;
    private PeerConnectionFactory factory;
    private PeerConnection peer;
    private AudioSource audioSource;
    private AudioTrack localAudio;
    private AudioManager audioManager;
    private final List<PeerConnection.IceServer> configuredIceServers = new ArrayList<>();
    private final List<IceCandidate> pendingIce = new ArrayList<>();
    private final AudioManager.OnAudioFocusChangeListener audioFocusListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_GAIN && peer != null) {
            try { peer.setAudioPlayout(true); } catch (Exception ignored) {}
        }
    };
    private Object audioFocusRequest;
    private AudioDeviceInfo previousCommunicationDevice;
    private boolean communicationDeviceChanged;
    private boolean audioFocusGranted;
    private boolean audioManagerConfigured;
    private int previousAudioMode = AudioManager.MODE_NORMAL;
    private boolean previousSpeakerphoneOn;
    private boolean previousMicrophoneMute;
    private String roomId = "";
    private String roomCode = "";
    private String roomSecret = "";
    private String participantToken = "";
    private String topic = "";
    private String joinRef = "1";
    private int nextRef = 1;
    private boolean host;
    private volatile boolean channelJoined;
    private volatile boolean privateMode;
    private boolean privatePolling;
    private long signalCursor;
    private int privateFailures;
    private final ExecutorService privateSignals = new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(128),new ThreadPoolExecutor.AbortPolicy());
    private volatile boolean closed;
    private boolean offerStarted;
    private boolean remoteDescriptionSet;
    private boolean receivedOffer;
    private boolean micEnabled;
    private volatile boolean callConnected;

    private final Runnable realtimeHeartbeat = new Runnable() {
        @Override public void run() {
            if (closed || socket == null || !channelJoined) return;
            try {
                JSONObject message = new JSONObject();
                message.put("topic", "phoenix");
                message.put("event", "heartbeat");
                message.put("payload", new JSONObject());
                message.put("ref", String.valueOf(++nextRef));
                message.put("join_ref", JSONObject.NULL);
                socket.send(message.toString());
            } catch (Exception ignored) {}
            main.postDelayed(this, 20000);
        }
    };

    private final Runnable peerReadyRetry = new Runnable() {
        @Override public void run() {
            if (closed || host || !channelJoined || receivedOffer) return;
            sendSignal("peer-ready", new JSONObject());
            if (!privateMode) main.postDelayed(this, 1800);
        }
    };

    private final Runnable roomHeartbeat = new Runnable() {
        @Override public void run() {
            if (closed || roomId.isEmpty() || participantToken.isEmpty()) return;
            API_EXECUTOR.execute(() -> {
                try {
                    JSONObject body = new JSONObject();
                    body.put("action", "heartbeat");
                    body.put("room_id", roomId);
                    body.put("participant_token", participantToken);
                    postFunction(body);
                } catch (RoomApiException error) {
                    if (error.isTerminalRoomError()) main.post(() -> endFromRemote());
                } catch (Exception ignored) { /* Transient network failure: retry next heartbeat. */ }
            });
            main.postDelayed(this, 60000);
        }
    };

    public VoiceRoomClient(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
    }

    public void createRoom() {
        if (closed) return;
        notifyStatus("در حال ایجاد اتاق مکالمه...");
        API_EXECUTOR.execute(() -> {
            try {
                JSONObject request = new JSONObject();
                request.put("action", "create");
                request.put("signaling_version", 2);
                JSONObject result = postFunction(request);
                if (closed) { releaseAbandonedRoom(result); return; }
                roomId = result.getString("room_id");
                roomCode = result.getString("code");
                roomSecret = result.getString("room_secret");
                participantToken = result.getString("participant_token");
                host = true;
                fetchIceServers();
                topic = "realtime:voice-" + roomSecret;
                if (closed) { releaseAbandonedRoom(result); return; }
                main.post(() -> { if (!closed) listener.onRoomCreated(roomCode); });
                main.postDelayed(roomHeartbeat, 60000);
                if ("waiting".equals(result.optString("signaling_mode"))) main.post(this::startPrivatePolling);
                else connectRealtime();
            } catch (Exception e) {
                notifyError(messageFor(e, "ساخت اتاق انجام نشد. اتصال اینترنت را بررسی کنید."));
            }
        });
    }

    public void joinRoom(String code) {
        if (closed) return;
        notifyStatus("در حال بررسی کد اتصال...");
        API_EXECUTOR.execute(() -> {
            try {
                JSONObject request = new JSONObject();
                request.put("action", "join");
                request.put("signaling_version", 2);
                request.put("code", code);
                JSONObject result = postFunction(request);
                if (closed) { releaseAbandonedRoom(result); return; }
                roomId = result.getString("room_id");
                roomSecret = result.getString("room_secret");
                participantToken = result.getString("participant_token");
                roomCode = code;
                host = false;
                fetchIceServers();
                topic = "realtime:voice-" + roomSecret;
                if (closed) { releaseAbandonedRoom(result); return; }
                main.postDelayed(roomHeartbeat, 60000);
                if ("private".equals(result.optString("signaling_mode"))) main.post(this::startPrivatePolling);
                else connectRealtime();
            } catch (Exception e) {
                notifyError(messageFor(e, "ورود به اتاق انجام نشد. کد را بررسی کنید."));
            }
        });
    }

    private void releaseAbandonedRoom(JSONObject result) {
        try {
            JSONObject request = new JSONObject();
            request.put("action","leave");
            request.put("room_id",result.getString("room_id"));
            request.put("participant_token",result.getString("participant_token"));
            postFunction(request);
        } catch (Exception ignored) { /* Server expiry is the final cleanup fallback. */ }
    }

    private JSONObject postFunction(JSONObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(FUNCTION_URL).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(15000);
            connection.setDoOutput(true);
            connection.setRequestProperty("apikey", SUPABASE_KEY);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            byte[] request = body.toString().getBytes("UTF-8");
            connection.setFixedLengthStreamingMode(request.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(request);
            }
            int status = connection.getResponseCode();
            InputStream input = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
            String response = readAll(input);
            if (status < 200 || status >= 300) {
                String code = "";
                try { code = new JSONObject(response).optString("error", ""); } catch (Exception ignored) {}
                throw new RoomApiException(status, code);
            }
            return response.isEmpty() ? new JSONObject() : new JSONObject(response);
        } finally {
            connection.disconnect();
        }
    }

    private String readAll(InputStream input) throws Exception {
        if (input == null) return "";
        return new String(com.telefonhooshmand.app.network.JsonApi.readBounded(input, 262144), "UTF-8");
    }

    private void fetchIceServers() {
        List<PeerConnection.IceServer> resolved = new ArrayList<>();
        try {
            JSONObject request = new JSONObject();
            request.put("action", "ice");
            request.put("room_id", roomId);
            request.put("participant_token", participantToken);
            JSONObject response = postFunction(request);
            JSONArray servers = response.optJSONArray("ice_servers");
            if (servers != null) {
                for (int i = 0; i < servers.length(); i++) {
                    JSONObject server = servers.optJSONObject(i);
                    if (server == null) continue;
                    String username = server.optString("username", "");
                    String credential = server.optString("credential", "");
                    JSONArray urls = server.optJSONArray("urls");
                    if (urls != null) {
                        for (int j = 0; j < urls.length(); j++) {
                            String url = urls.optString(j, "");
                            if (url.isEmpty()) continue;
                            PeerConnection.IceServer.Builder builder = PeerConnection.IceServer.builder(url);
                            if (!username.isEmpty()) builder.setUsername(username);
                            if (!credential.isEmpty()) builder.setPassword(credential);
                            resolved.add(builder.createIceServer());
                        }
                    } else {
                        String url = server.optString("urls", "");
                        if (!url.isEmpty()) {
                            PeerConnection.IceServer.Builder builder = PeerConnection.IceServer.builder(url);
                            if (!username.isEmpty()) builder.setUsername(username);
                            if (!credential.isEmpty()) builder.setPassword(credential);
                            resolved.add(builder.createIceServer());
                        }
                    }
                }
            }
        } catch (Exception ignored) {}

        configuredIceServers.clear();
        if (resolved.isEmpty()) {
            configuredIceServers.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());
            configuredIceServers.add(PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer());
            notifyStatus("در حال آماده‌سازی مسیر مستقیم صدا...");
        } else {
            configuredIceServers.addAll(resolved);
            notifyStatus("مسیرهای ارتباط صوتی آماده شدند؛ در حال اتصال...");
        }
    }

    private void startPrivatePolling() {
        if (closed || privatePolling) return;
        privatePolling = true;
        main.post(privatePoll);
    }

    private JSONObject privateRequest(String action) throws Exception {
        JSONObject body = new JSONObject();
        body.put("action", action);
        body.put("room_id", roomId);
        body.put("participant_token", participantToken);
        return body;
    }

    // One in-flight poll; all sends use the same bounded executor. A v2 pair
    // must not fall back to the public topic after private mode is negotiated.
    private final Runnable privatePoll = new Runnable() {
        @Override public void run() {
            if (closed || !privatePolling) return;
            final long after = signalCursor;
            try {
                privateSignals.execute(() -> {
                    if (closed) return;
                    try {
                        JSONObject body = privateRequest("signal_sync");
                        body.put("after", after);
                        JSONObject result = postFunction(body);
                        main.post(() -> acceptPrivateSync(result));
                    } catch (Exception error) {
                        main.post(() -> privatePollFailed(error));
                    }
                });
            } catch (RejectedExecutionException error) {
                if (!closed) failSignaling("صف ارتباط خصوصی تکمیل شده است.");
            }
        }
    };

    private void privatePollFailed(Exception error) {
        if (closed || !privatePolling) return;
        if (error instanceof RoomApiException && ((RoomApiException)error).isTerminalRoomError()) {
            endFromRemote();
            return;
        }
        if (++privateFailures >= 3) {
            failSignaling("ارتباط خصوصی برقرار نیست. دوباره به اتاق متصل شوید.");
            return;
        }
        main.postDelayed(privatePoll, 1500);
    }

    private void acceptPrivateSync(JSONObject result) {
        if (closed || !privatePolling) return;
        privateFailures = 0;
        String mode = result.optString("mode");
        if ("waiting".equals(mode) && host && !privateMode) {
            main.postDelayed(privatePoll, 1500);
            return;
        }
        if ("legacy".equals(mode) && host && !privateMode) {
            // The authenticated server confirmed that an older browser or APK
            // joined. Its existing public-topic protocol is unchanged.
            privatePolling = false;
            privateSignals.shutdown();
            connectRealtime();
            return;
        }
        if (!"private".equals(mode)) {
            failSignaling("پروتکل ارتباط خصوصی معتبر نیست.");
            return;
        }
        if (!privateMode) {
            privateMode = true;
            channelJoined = true;
            if (host) notifyStatus("اتصال خصوصی آماده شد؛ در حال برقراری تماس...");
            else {
                listener.onRoomJoined();
                main.post(peerReadyRetry);
            }
        }
        JSONArray signals = result.optJSONArray("signals");
        if (signals == null || signals.length() > 2) {
            failSignaling("پاسخ سیگنالینگ خصوصی معتبر نیست.");
            return;
        }
        for (int i=0;i<signals.length()&&!closed;i++) {
            JSONObject item = signals.optJSONObject(i);
            if (item == null) continue;
            long id = item.optLong("id",0);
            JSONObject payload = item.optJSONObject("payload");
            if (id <= signalCursor || payload == null) continue;
            signalCursor = id;
            handleSignal(item.optString("event"),payload);
        }
        if (!closed && privatePolling) main.postDelayed(privatePoll, signals.length()==2?100:(callConnected?2500:600));
    }

    private void sendPrivateSignal(String name, JSONObject signal) {
        if (closed || !privateMode || !channelJoined) return;
        final String snapshot = signal.toString();
        try {
            privateSignals.execute(() -> {
                if (closed) return;
                try {
                    JSONObject body = privateRequest("signal_send");
                    body.put("event",name);
                    body.put("payload",new JSONObject(snapshot));
                    postFunction(body);
                } catch (RoomApiException error) {
                    if (error.isTerminalRoomError()) main.post(this::endFromRemote);
                    else failSignaling("ارسال پیام اتصال خصوصی رد شد.");
                } catch (Exception error) {
                    failSignaling("ارسال پیام اتصال خصوصی ناموفق بود.");
                }
            });
        } catch (RejectedExecutionException error) {
            if (!closed) failSignaling("صف ارتباط خصوصی تکمیل شده است.");
        }
    }

    private void connectRealtime() {
        if(closed)return;
        String url = REALTIME_URL + "?apikey=" + Uri.encode(SUPABASE_KEY) + "&vsn=1.0.0";
        Request request = new Request.Builder().url(url).build();
        socket = http.newWebSocket(request, new WebSocketListener() {
            @Override public void onOpen(WebSocket webSocket, Response response) {
                if(closed){webSocket.close(1000,"room closed");return;}
                try {
                    JSONObject config = new JSONObject();
                    JSONObject broadcast = new JSONObject();
                    broadcast.put("ack", false);
                    broadcast.put("self", false);
                    JSONObject presence = new JSONObject();
                    presence.put("enabled", false);
                    config.put("broadcast", broadcast);
                    config.put("presence", presence);
                    config.put("private", false);

                    JSONObject payload = new JSONObject();
                    payload.put("config", config);
                    JSONObject join = new JSONObject();
                    join.put("topic", topic);
                    join.put("event", "phx_join");
                    join.put("payload", payload);
                    join.put("ref", joinRef);
                    join.put("join_ref", joinRef);
                    if (!webSocket.send(join.toString())) {
                        failSignaling("ارسال درخواست ورود به اتاق ناموفق بود.");
                        return;
                    }
                    notifyStatus("در حال اتصال به اتاق...");
                } catch (Exception e) {
                    failSignaling("آماده‌سازی ارتباط زنده ناموفق بود.");
                }
            }

            @Override public void onMessage(WebSocket webSocket, String text) {
                if(!closed && text.length()<=131072) main.post(() -> { if(!closed)handleRealtimeMessage(text); });
            }

            @Override public void onFailure(WebSocket webSocket, Throwable error, Response response) {
                failSignaling("ارتباط زنده قطع شد. برای اتصال مجدد، دوباره وارد اتاق شوید.");
            }

            @Override public void onClosed(WebSocket webSocket, int code, String reason) {
                failSignaling("ارتباط با اتاق بسته شد.");
            }
        });
    }

    private void handleRealtimeMessage(String raw) {
        try {
            JSONObject message = new JSONObject(raw);
            String event = message.optString("event", "");
            JSONObject payload = message.optJSONObject("payload");
            if ("phx_reply".equals(event)) {
                if (!topic.equals(message.optString("topic")) || !joinRef.equals(message.optString("ref")) || channelJoined) return;
                if (payload != null && "ok".equals(payload.optString("status"))) {
                    channelJoined = true;
                    main.removeCallbacks(realtimeHeartbeat);
                    main.post(realtimeHeartbeat);
                    if (host) {
                        notifyStatus("اتاق ساخته شد؛ منتظر نفر دوم هستیم.");
                    } else {
                        notifyStatus("به اتاق متصل شدی؛ منتظر برقراری تماس...");
                        main.post(() -> { if (!closed) listener.onRoomJoined(); });
                        main.removeCallbacks(peerReadyRetry);
                        main.post(peerReadyRetry);
                    }
                } else if (payload != null && "error".equals(payload.optString("status"))) {
                    failSignaling("ورود به کانال مکالمه رد شد. دوباره تلاش کنید.");
                }
                return;
            }
            if (topic.equals(message.optString("topic")) && ("phx_error".equals(event) || "phx_close".equals(event))) {
                failSignaling("ارتباط زنده اتاق پایان یافت.");
                return;
            }
            if (!channelJoined || !topic.equals(message.optString("topic")) || !"broadcast".equals(event) || payload == null) return;
            String signalName = payload.optString("event", "");
            JSONObject signal = payload.optJSONObject("payload");
            if (signal == null) return;
            handleSignal(signalName, signal);
        } catch (Exception ignored) {}
    }

    private void handleSignal(String name, JSONObject signal) {
        if(closed)return;
        if ("peer-ready".equals(name) && host) {
            if (!offerStarted) {
                offerStarted = true;
                main.post(() -> { if (!closed) listener.onPeerReady(); });
                createOffer();
            }
            return;
        }
        if ("offer".equals(name) && !host && !receivedOffer) {
            if(!"offer".equals(signal.optString("type"))||signal.optString("sdp").length()<1||signal.optString("sdp").length()>65536)return;
            receivedOffer = true;
            main.removeCallbacks(peerReadyRetry);
            ensurePeerConnection();
            try {
                SessionDescription offer = new SessionDescription(
                        SessionDescription.Type.fromCanonicalForm(signal.getString("type")),
                        signal.getString("sdp"));
                peer.setRemoteDescription(new SimpleSdpObserver() {
                    @Override public void onSetSuccess() {
                        remoteDescriptionSet = true;
                        flushPendingIce();
                        createAnswer();
                    }
                    @Override public void onSetFailure(String error) {
                        notifyError("دریافت اطلاعات تماس ناموفق بود.");
                    }
                }, offer);
            } catch (Exception e) {
                notifyError("اطلاعات تماس معتبر نیست.");
            }
            return;
        }
        if ("answer".equals(name) && host && offerStarted && !remoteDescriptionSet && peer!=null) {
            if(!"answer".equals(signal.optString("type"))||signal.optString("sdp").length()<1||signal.optString("sdp").length()>65536)return;
            try {
                SessionDescription answer = new SessionDescription(
                        SessionDescription.Type.fromCanonicalForm(signal.getString("type")),
                        signal.getString("sdp"));
                peer.setRemoteDescription(new SimpleSdpObserver() {
                    @Override public void onSetSuccess() {
                        remoteDescriptionSet = true;
                        flushPendingIce();
                    }
                    @Override public void onSetFailure(String error) {
                        notifyError("تأیید تماس ناموفق بود.");
                    }
                }, answer);
            } catch (Exception e) {
                notifyError("پاسخ تماس معتبر نیست.");
            }
            return;
        }
        if ("ice".equals(name)) {
            if(signal.optString("sdp").isEmpty()||signal.optString("sdp").length()>4096||signal.optInt("sdpMLineIndex",-1)<0||signal.optInt("sdpMLineIndex",-1)>32)return;
            try {
                IceCandidate candidate = new IceCandidate(
                        signal.optString("sdpMid", "audio"),
                        signal.optInt("sdpMLineIndex", 0),
                        signal.getString("sdp"));
                if (peer != null && remoteDescriptionSet) peer.addIceCandidate(candidate);
                else if(pendingIce.size()<256)pendingIce.add(candidate);
            } catch (Exception ignored) {}
            return;
        }
        if ("hangup".equals(name)) endFromRemote();
    }

    // A terminal signaling failure is not an ICE reconnect: stop local audio and
    // release the server room rather than silently leaving a microphone active.
    private void failSignaling(String message) {
        main.post(() -> {
            if (closed) return;
            leave();
            listener.onError(message);
            listener.onEnded();
        });
    }

    // Called on the main thread: a server-confirmed invalid/closed room must not
    // retain a live microphone, peer connection, or heartbeat.
    private void endFromRemote() {
        if (closed) return;
        closed = true;
        main.removeCallbacks(peerReadyRetry);
        main.removeCallbacks(realtimeHeartbeat);
        main.removeCallbacks(roomHeartbeat);
        closeSocket();
        disposeRtc();
        listener.onEnded();
    }

    private void sendSignal(String name, JSONObject signal) {
        if (closed || !channelJoined) return;
        if (privateMode) { sendPrivateSignal(name,signal); return; }
        if (socket == null) return;
        try {
            JSONObject payload = new JSONObject();
            payload.put("type", "broadcast");
            payload.put("event", name);
            payload.put("payload", signal);
            JSONObject message = new JSONObject();
            message.put("topic", topic);
            message.put("event", "broadcast");
            message.put("payload", payload);
            message.put("ref", String.valueOf(++nextRef));
            message.put("join_ref", joinRef);
            socket.send(message.toString());
        } catch (Exception ignored) {}
    }

    private void ensurePeerConnection() {
        if (peer != null) return;
        try {
            configureAudioRoute();
            synchronized (VoiceRoomClient.class) {
                if (!factoryInitialized) {
                    PeerConnectionFactory.initialize(
                            PeerConnectionFactory.InitializationOptions.builder(appContext)
                                    .createInitializationOptions());
                    factoryInitialized = true;
                }
            }
            factory = PeerConnectionFactory.builder().createPeerConnectionFactory();
            audioSource = factory.createAudioSource(new MediaConstraints());
            localAudio = factory.createAudioTrack("TH_AUDIO_TRACK", audioSource);
            localAudio.setEnabled(micEnabled);

            List<PeerConnection.IceServer> iceServers = configuredIceServers.isEmpty()
                    ? new ArrayList<>() : new ArrayList<>(configuredIceServers);
            if (iceServers.isEmpty()) {
                iceServers.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());
                iceServers.add(PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer());
            }
            PeerConnection.RTCConfiguration configuration = new PeerConnection.RTCConfiguration(iceServers);
            configuration.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
            peer = factory.createPeerConnection(configuration, new PeerConnection.Observer() {
                @Override public void onSignalingChange(PeerConnection.SignalingState state) {}
                @Override public void onIceConnectionChange(PeerConnection.IceConnectionState state) {
                    if (state == PeerConnection.IceConnectionState.CONNECTED ||
                            state == PeerConnection.IceConnectionState.COMPLETED) {
                        if (!callConnected) {
                            callConnected = true;
                            main.post(() -> { if(!closed)listener.onCallConnected(); });
                        }
                    } else if (state == PeerConnection.IceConnectionState.FAILED) {
                        callConnected = false;
                        notifyError("ارتباط صوتی برقرار نشد؛ اینترنت یا دسترسی شبکه به سرور واسط TURN را بررسی کنید.");
                    } else if (state == PeerConnection.IceConnectionState.DISCONNECTED) {
                        callConnected = false;
                        notifyStatus("ارتباط ناپایدار است؛ در حال تلاش برای اتصال مجدد...");
                    } else if (state == PeerConnection.IceConnectionState.CLOSED) {
                        callConnected = false;
                    }
                }
                @Override public void onIceConnectionReceivingChange(boolean receiving) {}
                @Override public void onIceGatheringChange(PeerConnection.IceGatheringState state) {}
                @Override public void onIceCandidate(IceCandidate candidate) {
                    try {
                        JSONObject data = new JSONObject();
                        data.put("sdpMid", candidate.sdpMid);
                        data.put("sdpMLineIndex", candidate.sdpMLineIndex);
                        data.put("sdp", candidate.sdp);
                        sendSignal("ice", data);
                    } catch (Exception ignored) {}
                }
                @Override public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
                @Override public void onAddStream(org.webrtc.MediaStream stream) {
                    if (stream != null && stream.audioTracks != null) {
                        for (AudioTrack track : stream.audioTracks) enableRemoteAudioTrack(track);
                    }
                }
                @Override public void onRemoveStream(org.webrtc.MediaStream stream) {}
                @Override public void onDataChannel(org.webrtc.DataChannel channel) {}
                @Override public void onRenegotiationNeeded() {}
                @Override public void onAddTrack(org.webrtc.RtpReceiver receiver, org.webrtc.MediaStream[] streams) {
                    try {
                        org.webrtc.MediaStreamTrack track = receiver == null ? null : receiver.track();
                        if (track instanceof AudioTrack) enableRemoteAudioTrack((AudioTrack) track);
                    } catch (Exception ignored) {}
                }
            });
            if (peer == null) throw new IllegalStateException("peer_connection_create_failed");
            peer.setAudioPlayout(true);
            peer.setAudioRecording(true);
            peer.addTrack(localAudio, Collections.singletonList("TH_AUDIO_STREAM"));
        } catch (Exception e) {
            try { if (peer != null) { peer.close(); peer.dispose(); } } catch (Exception ignored) {}
            peer = null;
            try { if (localAudio != null) localAudio.dispose(); } catch (Exception ignored) {}
            localAudio = null;
            try { if (audioSource != null) audioSource.dispose(); } catch (Exception ignored) {}
            audioSource = null;
            try { if (factory != null) factory.dispose(); } catch (Exception ignored) {}
            factory = null;
            restoreAudioRoute();
            notifyError("راه‌اندازی صدای زنده ناموفق بود. مجوز میکروفون و سازگاری دستگاه را بررسی کنید.");
        }
    }

    private void enableRemoteAudioTrack(AudioTrack track) {
        if (track == null) return;
        try {
            track.setEnabled(true);
            track.setVolume(1.0);
            notifyStatus("ترک صدای طرف مقابل دریافت شد.");
        } catch (Exception ignored) {}
    }

    private void configureAudioRoute() {
        try {
            audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
            if (audioManager == null) return;
            previousAudioMode = audioManager.getMode();
            previousSpeakerphoneOn = audioManager.isSpeakerphoneOn();
            previousMicrophoneMute = audioManager.isMicrophoneMute();
            audioManagerConfigured = true;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                AudioAttributes attributes = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build();
                AudioFocusRequest request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(attributes)
                        .setOnAudioFocusChangeListener(audioFocusListener)
                        .setAcceptsDelayedFocusGain(false)
                        .build();
                audioFocusRequest = request;
                audioFocusGranted = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            } else {
                audioFocusGranted = audioManager.requestAudioFocus(
                        audioFocusListener,
                        AudioManager.STREAM_VOICE_CALL,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            }

            audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
            audioManager.setMicrophoneMute(false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                previousCommunicationDevice = audioManager.getCommunicationDevice();
                for (AudioDeviceInfo device : audioManager.getAvailableCommunicationDevices()) {
                    if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                        communicationDeviceChanged = audioManager.setCommunicationDevice(device);
                        break;
                    }
                }
            }
            if (!communicationDeviceChanged) audioManager.setSpeakerphoneOn(true);
        } catch (Exception ignored) {
            try {
                if (audioManager != null) {
                    audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
                    audioManager.setSpeakerphoneOn(true);
                }
            } catch (Exception ignoredAgain) {}
        }
    }

    private void restoreAudioRoute() {
        if (audioManager == null || !audioManagerConfigured) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && communicationDeviceChanged) {
                boolean restored = false;
                if (previousCommunicationDevice != null) {
                    for (AudioDeviceInfo device : audioManager.getAvailableCommunicationDevices()) {
                        if (device.getId() == previousCommunicationDevice.getId()) {
                            restored = audioManager.setCommunicationDevice(device);
                            break;
                        }
                    }
                }
                if (!restored) audioManager.clearCommunicationDevice();
            } else {
                audioManager.setSpeakerphoneOn(previousSpeakerphoneOn);
            }
            audioManager.setMicrophoneMute(previousMicrophoneMute);
            audioManager.setMode(previousAudioMode);
        } catch (Exception ignored) {}
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioFocusRequest != null) {
                audioManager.abandonAudioFocusRequest((AudioFocusRequest) audioFocusRequest);
            } else if (audioFocusGranted) {
                audioManager.abandonAudioFocus(audioFocusListener);
            }
        } catch (Exception ignored) {}
        audioFocusRequest = null;
        audioFocusGranted = false;
        audioManagerConfigured = false;
        communicationDeviceChanged = false;
        previousCommunicationDevice = null;
        audioManager = null;
    }

    private void createOffer() {
        ensurePeerConnection();
        if (peer == null) return;
        peer.createOffer(new SimpleSdpObserver() {
            @Override public void onCreateSuccess(SessionDescription description) {
                peer.setLocalDescription(new SimpleSdpObserver() {
                    @Override public void onSetSuccess() {
                        try {
                            JSONObject data = new JSONObject();
                            data.put("type", description.type.canonicalForm());
                            data.put("sdp", description.description);
                            sendSignal("offer", data);
                            notifyStatus("در حال برقراری ارتباط صوتی...");
                        } catch (Exception e) {
                            notifyError("ارسال درخواست تماس ناموفق بود.");
                        }
                    }
                    @Override public void onSetFailure(String error) {
                        notifyError("آماده‌سازی تماس ناموفق بود.");
                    }
                }, description);
            }
            @Override public void onCreateFailure(String error) {
                notifyError("ساخت درخواست تماس ناموفق بود.");
            }
        }, new MediaConstraints());
    }

    private void createAnswer() {
        if (peer == null) return;
        peer.createAnswer(new SimpleSdpObserver() {
            @Override public void onCreateSuccess(SessionDescription description) {
                peer.setLocalDescription(new SimpleSdpObserver() {
                    @Override public void onSetSuccess() {
                        try {
                            JSONObject data = new JSONObject();
                            data.put("type", description.type.canonicalForm());
                            data.put("sdp", description.description);
                            sendSignal("answer", data);
                            notifyStatus("در حال تکمیل تماس صوتی...");
                        } catch (Exception e) {
                            notifyError("ارسال پاسخ تماس ناموفق بود.");
                        }
                    }
                    @Override public void onSetFailure(String error) {
                        notifyError("آماده‌سازی پاسخ تماس ناموفق بود.");
                    }
                }, description);
            }
            @Override public void onCreateFailure(String error) {
                notifyError("ساخت پاسخ تماس ناموفق بود.");
            }
        }, new MediaConstraints());
    }

    private void flushPendingIce() {
        if (peer == null || !remoteDescriptionSet) return;
        for (IceCandidate candidate : new ArrayList<>(pendingIce)) peer.addIceCandidate(candidate);
        pendingIce.clear();
    }

    public void setMicEnabled(boolean enabled) {
        if (closed) return;
        micEnabled = enabled;
        if (localAudio != null) localAudio.setEnabled(enabled);
        main.post(() -> { if(!closed)listener.onMicChanged(enabled); });
    }

    public boolean isConnected() { return !closed && callConnected; }
    public boolean isMicEnabled() { return micEnabled; }
    public String getRoomCode() { return roomCode; }

    public void leave() {
        if (closed) return;
        if (!privateMode) sendSignal("hangup", new JSONObject());
        closed = true;
        main.removeCallbacks(realtimeHeartbeat);
        main.removeCallbacks(peerReadyRetry);
        main.removeCallbacks(roomHeartbeat);
        closeSocket();
        disposeRtc();
        if (!roomId.isEmpty() && !participantToken.isEmpty()) {
            API_EXECUTOR.execute(() -> {
                try {
                    JSONObject request = new JSONObject();
                    request.put("action", "leave");
                    request.put("room_id", roomId);
                    request.put("participant_token", participantToken);
                    postFunction(request);
                } catch (Exception ignored) {}
            });
        }
    }

    private void closeSocket() {
        privatePolling = false;
        main.removeCallbacks(privatePoll);
        privateSignals.shutdownNow();
        main.removeCallbacks(realtimeHeartbeat);
        WebSocket active = socket;
        socket = null;
        channelJoined = false;
        if (active != null) {
            try { active.close(1000, "voice room closed"); } catch (Exception ignored) {}
        }
    }

    private void disposeRtc() {
        micEnabled = false;
        callConnected = false;
        remoteDescriptionSet = false;
        pendingIce.clear();
        try { if (peer != null) { peer.close(); peer.dispose(); } } catch (Exception ignored) {}
        peer = null;
        try { if (localAudio != null) localAudio.dispose(); } catch (Exception ignored) {}
        localAudio = null;
        try { if (audioSource != null) audioSource.dispose(); } catch (Exception ignored) {}
        audioSource = null;
        try { if (factory != null) factory.dispose(); } catch (Exception ignored) {}
        factory = null;
        restoreAudioRoute();
        configuredIceServers.clear();
    }

    private void notifyStatus(String message) {
        main.post(() -> { if (!closed) listener.onStatus(message); });
    }

    private void notifyError(String message) {
        main.post(() -> { if (!closed) listener.onError(message); });
    }

    private String messageFor(Exception error, String fallback) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) return fallback;
        if (message.contains("room_not_found")) return "کد اتاق پیدا نشد یا مهلت آن تمام شده است.";
        if (message.contains("room_full") || message.contains("room_already_joined")) return "این اتاق قبلاً پر شده است.";
        if (message.contains("too_many_attempts")) return "تعداد تلاش‌ها زیاد است؛ کمی بعد دوباره امتحان کنید.";
        if (message.contains("invalid_room_code")) return "کد اتصال باید شش رقم باشد.";
        if (message.contains("Failed to connect") || message.contains("timeout")) return "اتصال اینترنت برقرار نیست.";
        return fallback;
    }

    private abstract static class SimpleSdpObserver implements SdpObserver {
        @Override public void onCreateSuccess(SessionDescription description) {}
        @Override public void onSetSuccess() {}
        @Override public void onCreateFailure(String error) {}
        @Override public void onSetFailure(String error) {}
    }
}
