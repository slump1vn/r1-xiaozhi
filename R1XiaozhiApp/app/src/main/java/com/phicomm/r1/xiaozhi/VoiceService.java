package com.phicomm.r1.xiaozhi;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.json.JSONException;
import org.json.JSONObject;

import org.vosk.Model;

import java.io.File;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * One conversation with a xiaozhi-esp32-server:
 * OTA lookup, WebSocket, "hello", then turns of listen -> stt -> tts until silence.
 * The microphone is not sent while the reply plays, because this audio path has no echo cancelling.
 */
public class VoiceService extends Service {
    static final String ACTION_TOGGLE = "toggle";
    static final String ACTION_RELOAD_WAKE = "reload_wake";

    private static final String TAG = "R1Xiaozhi";
    private static final long SILENCE_TIMEOUT_MS = 15000;
    private static final long REPLY_TIMEOUT_MS = 45000;
    private static final long ECHO_TAIL_MS = 700;

    private enum State { IDLE, CONNECTING, LISTENING, THINKING, SPEAKING }

    private volatile State state = State.IDLE;
    private HandlerThread thread;
    private Handler handler;
    private Speaker speaker;
    private Microphone microphone;
    private ToneGenerator tone;
    private PowerManager.WakeLock wakeLock;
    private volatile Client client;
    private String sessionId = "";
    private String testWav;
    private Model wakeModel;
    private WakeWord wakeWord;

    private final Runnable timeout = new Runnable() {
        @Override
        public void run() {
            endSession("timeout");
        }
    };

    private final Runnable listenAgain = new Runnable() {
        @Override
        public void run() {
            listen();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        thread = new HandlerThread("voice");
        thread.start();
        handler = new Handler(thread.getLooper());
        speaker = new Speaker();
        tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 70);
        wakeLock = ((PowerManager) getSystemService(Context.POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG);
        wakeLock.setReferenceCounted(false);
        startForeground(1, new Notification.Builder(this)
                .setContentTitle("R1 Xiaozhi")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .build());
        handler.post(new Runnable() {
            @Override
            public void run() {
                loadWakeModel();
            }
        });
    }

    /** Loads the Vosk model (a few seconds) and starts listening for the wake phrase. */
    private void loadWakeModel() {
        stopWake();
        if (wakeModel != null) {
            wakeModel.close();
            wakeModel = null;
        }
        String path = Settings.modelPath(this);
        if (Settings.wakePhrase(this).isEmpty() || !new File(path, "am").isDirectory()) {
            Log.i(TAG, "wake phrase off (no phrase set or no model at " + path + ")");
            return;
        }
        try {
            wakeModel = new Model(path);
        } catch (Throwable e) {
            Log.e(TAG, "cannot load wake model", e);
            return;
        }
        startWake();
    }

    private void startWake() {
        if (wakeModel == null || wakeWord != null || state != State.IDLE) {
            return;
        }
        Log.i(TAG, "listening for \"" + Settings.wakePhrase(this) + "\"");
        wakeWord = new WakeWord(wakeModel, Settings.wakePhrase(this), Settings.wakeConfidence(this),
                new WakeWord.Listener() {
                    @Override
                    public void onWake() {
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (state == State.IDLE) {
                                    toggle(null);
                                }
                            }
                        });
                    }

                    @Override
                    public void onFailure(String reason) {
                        Log.w(TAG, "wake word: " + reason);
                    }
                });
    }

    private void stopWake() {
        if (wakeWord != null) {
            wakeWord.stop();
            wakeWord = null;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_RELOAD_WAKE.equals(intent.getAction())) {
            handler.post(new Runnable() {
                @Override
                public void run() {
                    loadWakeModel();
                }
            });
        }
        if (intent != null && ACTION_TOGGLE.equals(intent.getAction())) {
            final String wav = intent.getStringExtra("test_wav");
            handler.post(new Runnable() {
                @Override
                public void run() {
                    toggle(wav);
                }
            });
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        handler.post(new Runnable() {
            @Override
            public void run() {
                endSession("service stopped");
                stopWake();
                if (wakeModel != null) {
                    wakeModel.close();
                }
                speaker.release();
                tone.release();
                thread.quit();
            }
        });
        super.onDestroy();
    }

    /** Button: start a conversation, interrupt the reply, or stop listening. */
    private void toggle(String wav) {
        switch (state) {
            case IDLE:
                stopWake();
                testWav = wav;
                connect();
                break;
            case SPEAKING:
                send("abort", new JSONObject());
                speaker.flush();
                listen();
                break;
            default:
                endSession("button");
        }
    }

    private void connect() {
        String otaUrl = Settings.otaUrl(this);
        if (otaUrl.isEmpty()) {
            Log.w(TAG, "no OTA URL configured");
            tone.startTone(ToneGenerator.TONE_PROP_NACK, 300);
            startWake();
            return;
        }
        handler.removeCallbacks(startWakeLater);
        setState(State.CONNECTING);
        wakeLock.acquire();
        arm(REPLY_TIMEOUT_MS);
        try {
            OtaClient.Endpoint endpoint = OtaClient.fetch(this, otaUrl);
            Map<String, String> headers = new HashMap<>();
            headers.put("Authorization", "Bearer " + endpoint.token);
            headers.put("Protocol-Version", "1");
            headers.put("Device-Id", Settings.deviceId());
            headers.put("Client-Id", Settings.clientId(this));
            client = new Client(URI.create(endpoint.url), headers);
            client.connect();
        } catch (Exception e) {
            fail("cannot reach server: " + e);
        }
    }

    private void listen() {
        if (client == null) {
            return;
        }
        setState(State.LISTENING);
        try {
            send("listen", new JSONObject().put("state", "start").put("mode", "auto"));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        arm(SILENCE_TIMEOUT_MS);
    }

    private void onServerMessage(JSONObject message) {
        String type = message.optString("type");
        if ("hello".equals(type)) {
            sessionId = message.optString("session_id");
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 150);
            microphone = new Microphone(new Microphone.Sink() {
                @Override
                public boolean wantsAudio() {
                    return state == State.LISTENING;
                }

                @Override
                public void onFrame(byte[] opus) {
                    Client c = client;
                    if (c != null && c.isOpen()) {
                        c.send(opus);
                    }
                }

                @Override
                public void onFailure(final String reason) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            fail(reason);
                        }
                    });
                }
            }, testWav);
            // Let the beep finish before the microphone is streamed.
            handler.postDelayed(listenAgain, 250);
        } else if ("stt".equals(type)) {
            Log.i(TAG, "heard: " + message.optString("text"));
            setState(State.THINKING);
            arm(REPLY_TIMEOUT_MS);
        } else if ("tts".equals(type)) {
            String ttsState = message.optString("state");
            if ("start".equals(ttsState)) {
                handler.removeCallbacks(listenAgain);
                setState(State.SPEAKING);
                arm(REPLY_TIMEOUT_MS);
            } else if ("sentence_start".equals(ttsState)) {
                Log.i(TAG, "reply: " + message.optString("text"));
                arm(REPLY_TIMEOUT_MS);
            } else if ("stop".equals(ttsState)) {
                speaker.whenDrained(new Runnable() {
                    @Override
                    public void run() {
                        handler.postDelayed(listenAgain, ECHO_TAIL_MS);
                    }
                });
            }
        }
    }

    private void send(String type, JSONObject message) {
        Client c = client;
        if (c == null || !c.isOpen()) {
            return;
        }
        try {
            c.send(message.put("type", type).put("session_id", sessionId).toString());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private void arm(long delayMs) {
        handler.removeCallbacks(timeout);
        handler.postDelayed(timeout, delayMs);
    }

    private void fail(String reason) {
        tone.startTone(ToneGenerator.TONE_PROP_NACK, 300);
        endSession(reason);
    }

    private void endSession(String reason) {
        if (state == State.IDLE) {
            return;
        }
        Log.i(TAG, "session ended: " + reason);
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(listenAgain);
        setState(State.IDLE);
        if (microphone != null) {
            microphone.stop();
            microphone = null;
        }
        Client c = client;
        client = null;
        if (c != null) {
            c.close();
        }
        if ("button".equals(reason)) {
            speaker.flush();
        }
        wakeLock.release();
        // Give the speaker a moment to stop so the end of the reply is not taken for the phrase.
        handler.postDelayed(startWakeLater, 1000);
    }

    private final Runnable startWakeLater = new Runnable() {
        @Override
        public void run() {
            startWake();
        }
    };

    private void setState(State next) {
        if (state != next) {
            Log.i(TAG, "state " + state + " -> " + next);
            state = next;
        }
    }

    private final class Client extends WebSocketClient {
        Client(URI uri, Map<String, String> headers) {
            super(uri, headers);
        }

        @Override
        public void onOpen(ServerHandshake handshake) {
            try {
                send(new JSONObject()
                        .put("type", "hello")
                        .put("version", 1)
                        .put("transport", "websocket")
                        .put("audio_params", new JSONObject()
                                .put("format", "opus")
                                .put("sample_rate", Microphone.RATE)
                                .put("channels", 1)
                                .put("frame_duration", Microphone.FRAME_MS))
                        .toString());
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void onMessage(final String text) {
            handler.post(new Runnable() {
                @Override
                public void run() {
                    if (client != Client.this) {
                        return;
                    }
                    try {
                        onServerMessage(new JSONObject(text));
                    } catch (JSONException e) {
                        Log.w(TAG, "bad message: " + text);
                    }
                }
            });
        }

        @Override
        public void onMessage(ByteBuffer bytes) {
            final byte[] frame = new byte[bytes.remaining()];
            bytes.get(frame);
            // Same queue as the text messages, so audio stays ordered with "tts start/stop".
            handler.post(new Runnable() {
                @Override
                public void run() {
                    if (client == Client.this && state == State.SPEAKING) {
                        speaker.frame(frame);
                    }
                }
            });
        }

        @Override
        public void onClose(int code, final String reason, boolean remote) {
            handler.post(new Runnable() {
                @Override
                public void run() {
                    if (client == Client.this) {
                        // A goodbye that is still queued keeps playing.
                        endSession("server closed " + reason);
                    }
                }
            });
        }

        @Override
        public void onError(Exception e) {
            Log.w(TAG, "websocket: " + e);
        }
    }
}
