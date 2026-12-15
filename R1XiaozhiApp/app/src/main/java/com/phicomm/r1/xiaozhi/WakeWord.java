package com.phicomm.r1.xiaozhi;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

/**
 * Listens for a spoken phrase with Vosk, restricted to a grammar of that phrase plus "unknown".
 * It owns the microphone while it runs and releases it as soon as the phrase is heard.
 */
final class WakeWord {
    interface Listener {
        void onWake();

        void onFailure(String reason);
    }

    private static final String TAG = "R1Xiaozhi";
    private static final int RATE = 16000;
    private static final int CHUNK = RATE / 10;

    private final Listener listener;
    private final Thread thread;
    private final Model model;
    private final String phrase;
    private final double minConfidence;
    private volatile boolean running = true;

    WakeWord(Model model, String phrase, double minConfidence, Listener listener) {
        this.model = model;
        this.phrase = phrase;
        this.minConfidence = minConfidence;
        this.listener = listener;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                listen();
            }
        }, "wakeword");
        thread.start();
    }

    /** Stops listening and waits until the microphone is free again. */
    void stop() {
        running = false;
        if (Thread.currentThread() == thread) {
            return;
        }
        try {
            thread.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void listen() {
        AudioRecord record = null;
        Recognizer recognizer = null;
        boolean heard = false;
        try {
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            record = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, CHUNK * 8));
            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                listener.onFailure("microphone unavailable");
                return;
            }
            String grammar = new JSONArray().put(phrase).put("[unk]").toString();
            recognizer = new Recognizer(model, RATE, grammar);
            recognizer.setWords(true);
            record.startRecording();
            short[] buffer = new short[CHUNK];
            while (running) {
                int n = record.read(buffer, 0, buffer.length);
                if (n <= 0) {
                    listener.onFailure("microphone read error " + n);
                    return;
                }
                if (recognizer.acceptWaveForm(buffer, n) && matches(recognizer.getResult())) {
                    heard = true;
                    break;
                }
            }
        } catch (Throwable e) {
            Log.e(TAG, "wake word stopped", e);
            listener.onFailure(e.toString());
        } finally {
            if (record != null) {
                record.release();
            }
            if (recognizer != null) {
                recognizer.close();
            }
        }
        if (heard && running) {
            listener.onWake();
        }
    }

    private boolean matches(String json) throws Exception {
        JSONObject result = new JSONObject(json);
        if (!result.optString("text").contains(phrase)) {
            return false;
        }
        JSONArray words = result.optJSONArray("result");
        double lowest = 1;
        for (int i = 0; words != null && i < words.length(); i++) {
            JSONObject word = words.getJSONObject(i);
            if (!"[unk]".equals(word.optString("word"))) {
                lowest = Math.min(lowest, word.optDouble("conf", 0));
            }
        }
        Log.i(TAG, "wake phrase heard, confidence " + lowest);
        return lowest >= minConfidence;
    }
}
