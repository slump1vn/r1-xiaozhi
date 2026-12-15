package com.phicomm.r1.xiaozhi;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Arrays;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusEncoder;

/** Reads 16 kHz mono audio and hands it over as 60 ms Opus frames. */
final class Microphone {
    interface Sink {
        boolean wantsAudio();

        void onFrame(byte[] opus);

        void onFailure(String reason);
    }

    private static final String TAG = "R1Xiaozhi";
    static final int RATE = 16000;
    static final int FRAME_MS = 60;
    private static final int FRAME = RATE * FRAME_MS / 1000;
    private static final float TARGET_PEAK = 12000f;
    private static final float MAX_GAIN = 8f;

    private final Sink sink;
    private final Thread thread;
    private final String testWav;
    private volatile boolean running = true;

    Microphone(Sink sink, String testWav) {
        this.sink = sink;
        this.testWav = testWav;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                capture();
            }
        }, "microphone");
        thread.start();
    }

    /** Stops capture and waits, so the next session can open the microphone. */
    void stop() {
        running = false;
        try {
            thread.join(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void capture() {
        AudioRecord record = null;
        InputStream wav = null;
        try {
            OpusEncoder encoder = new OpusEncoder(RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP);
            encoder.setComplexity(3);
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            record = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME * 8));
            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                sink.onFailure("microphone unavailable");
                return;
            }
            record.startRecording();
            short[] pcm = new short[FRAME];
            byte[] wavFrame = new byte[FRAME * 2];
            byte[] packet = new byte[1275];
            float gain = 1f;
            boolean wavDone = testWav == null;
            while (running) {
                int read = 0;
                while (read < FRAME && running) {
                    int n = record.read(pcm, read, FRAME - read);
                    if (n <= 0) {
                        sink.onFailure("microphone read error " + n);
                        return;
                    }
                    read += n;
                }
                if (!running) {
                    break;
                }
                if (!sink.wantsAudio()) {
                    // The test file is used for one turn only.
                    if (wav != null) {
                        wavDone = true;
                    }
                    continue;
                }
                if (!wavDone) {
                    // Test input: a 16 kHz mono WAV replaces the microphone, then silence ends the turn.
                    if (wav == null) {
                        wav = new FileInputStream(testWav);
                        wav.skip(44);
                    }
                    Arrays.fill(pcm, (short) 0);
                    int n = wav.read(wavFrame);
                    for (int i = 0; i + 1 < n; i += 2) {
                        pcm[i / 2] = (short) ((wavFrame[i] & 0xff) | (wavFrame[i + 1] << 8));
                    }
                } else {
                    gain = amplify(pcm, gain);
                }
                int size = encoder.encode(pcm, 0, FRAME, packet, 0, packet.length);
                sink.onFrame(Arrays.copyOf(packet, size));
            }
        } catch (Exception e) {
            Log.e(TAG, "microphone stopped", e);
            sink.onFailure(e.toString());
        } finally {
            if (record != null) {
                record.release();
            }
            if (wav != null) {
                try {
                    wav.close();
                } catch (Exception ignored) {
                    // nothing to do
                }
            }
        }
    }

    /** The R1's microphone is quiet across a room, so apply a slowly changing gain. */
    private static float amplify(short[] pcm, float gain) {
        int peak = 1;
        for (short s : pcm) {
            peak = Math.max(peak, Math.abs(s));
        }
        float wanted = Math.max(1f, Math.min(MAX_GAIN, TARGET_PEAK / peak));
        float next = wanted < gain ? wanted : gain + (wanted - gain) * 0.1f;
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(pcm[i] * next)));
        }
        return next;
    }
}
