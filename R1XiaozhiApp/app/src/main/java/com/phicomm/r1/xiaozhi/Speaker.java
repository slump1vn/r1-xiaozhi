package com.phicomm.r1.xiaozhi;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.util.Log;

import java.util.concurrent.LinkedBlockingQueue;

import io.github.jaredmdobson.concentus.OpusDecoder;

/** Decodes the server's Opus frames and plays them in order on its own thread. */
final class Speaker {
    private static final String TAG = "R1Xiaozhi";
    static final int RATE = 24000;
    private static final int MAX_FRAME = RATE * 120 / 1000;

    private final LinkedBlockingQueue<Object> queue = new LinkedBlockingQueue<>();
    private final AudioTrack track;
    private final Thread thread;
    private volatile boolean running = true;

    Speaker() {
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE / 2), AudioTrack.MODE_STREAM);
        track.play();
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                playLoop();
            }
        }, "speaker");
        thread.start();
    }

    void frame(byte[] opus) {
        queue.add(opus);
    }

    /** Runs the callback once everything queued before it has been handed to the audio track. */
    void whenDrained(Runnable callback) {
        queue.add(callback);
    }

    void flush() {
        queue.clear();
        track.pause();
        track.flush();
        track.play();
    }

    void release() {
        running = false;
        thread.interrupt();
    }

    private void playLoop() {
        short[] pcm = new short[MAX_FRAME];
        try {
            OpusDecoder decoder = new OpusDecoder(RATE, 1);
            while (running) {
                Object item = queue.take();
                if (item instanceof Runnable) {
                    ((Runnable) item).run();
                    continue;
                }
                byte[] opus = (byte[]) item;
                try {
                    int samples = decoder.decode(opus, 0, opus.length, pcm, 0, MAX_FRAME, false);
                    track.write(pcm, 0, samples);
                } catch (Exception e) {
                    Log.w(TAG, "bad audio frame: " + e);
                }
            }
        } catch (InterruptedException e) {
            // released
        } catch (Exception e) {
            Log.e(TAG, "speaker stopped", e);
        } finally {
            track.release();
        }
    }
}
