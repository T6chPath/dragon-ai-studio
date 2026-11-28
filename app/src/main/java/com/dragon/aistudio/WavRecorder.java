package com.dragon.aistudio;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.util.Base64;

import java.io.ByteArrayOutputStream;

/**
 * Records 16 kHz mono 16-bit PCM from the phone microphone (the format whisper.cpp
 * wants) and returns it as a WAV file. Uses Android's noise suppressor and gain
 * control when the phone has them. Audio stays in memory only.
 */
final class WavRecorder {
    static final int RATE = 16000;
    private static final int MAX_BYTES = RATE * 2 * 60; // 60 seconds

    private final Object lock = new Object();
    private final ByteArrayOutputStream pcm = new ByteArrayOutputStream(RATE * 2 * 8);
    private AudioRecord record;
    private NoiseSuppressor noise;
    private AutomaticGainControl gain;
    private Thread thread;
    private volatile boolean running;
    private volatile float level;

    boolean isRecording() { return running; }

    float level() { return level; }

    /** @return null on success, otherwise a message for the user. */
    String start() {
        synchronized (lock) {
            if (running) return null;
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) return "This phone cannot record 16 kHz audio";
            try {
                record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 2, RATE));
            } catch (SecurityException e) {
                return "permission";
            } catch (IllegalArgumentException e) {
                return "Microphone error: " + e.getMessage();
            }
            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                record.release();
                record = null;
                return "The microphone is busy (another app may be using it)";
            }
            int session = record.getAudioSessionId();
            try {
                if (NoiseSuppressor.isAvailable()) {
                    noise = NoiseSuppressor.create(session);
                    if (noise != null) noise.setEnabled(true);
                }
                if (AutomaticGainControl.isAvailable()) {
                    gain = AutomaticGainControl.create(session);
                    if (gain != null) gain.setEnabled(true);
                }
            } catch (RuntimeException ignored) {
                // Effects are optional.
            }
            pcm.reset();
            level = 0f;
            try {
                record.startRecording();
            } catch (IllegalStateException e) {
                releaseLocked();
                return "Could not start the microphone";
            }
            running = true;
            final AudioRecord rec = record;
            thread = new Thread(() -> loop(rec), "dragon-mic");
            thread.start();
            return null;
        }
    }

    private void loop(AudioRecord rec) {
        short[] buf = new short[RATE / 10]; // 100 ms
        byte[] bytes = new byte[buf.length * 2];
        while (running) {
            int n = rec.read(buf, 0, buf.length);
            if (n <= 0) continue;
            double sum = 0;
            for (int i = 0; i < n; i++) {
                short s = buf[i];
                sum += (double) s * s;
                bytes[2 * i] = (byte) (s & 0xff);
                bytes[2 * i + 1] = (byte) ((s >> 8) & 0xff);
            }
            level = (float) (Math.sqrt(sum / n) / 32768.0);
            synchronized (lock) {
                if (pcm.size() + n * 2 <= MAX_BYTES) pcm.write(bytes, 0, n * 2);
            }
        }
    }

    /** Stops recording and returns the whole utterance as base64 WAV ("" if nothing). */
    String stop() {
        Thread t;
        synchronized (lock) {
            if (!running && record == null) return "";
            running = false;
            t = thread;
        }
        if (t != null) {
            try { t.join(800); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        synchronized (lock) {
            releaseLocked();
            String out = pcm.size() > 0 ? wavBase64(pcm.toByteArray()) : "";
            pcm.reset();
            level = 0f;
            return out;
        }
    }

    /** The audio so far, without stopping (for live partial transcripts). */
    String peek() {
        synchronized (lock) {
            return running && pcm.size() > 0 ? wavBase64(pcm.toByteArray()) : "";
        }
    }

    private void releaseLocked() {
        if (record != null) {
            try { record.stop(); } catch (IllegalStateException ignored) { }
            record.release();
            record = null;
        }
        if (noise != null) { noise.release(); noise = null; }
        if (gain != null) { gain.release(); gain = null; }
        thread = null;
    }

    private static String wavBase64(byte[] data) {
        byte[] wav = new byte[44 + data.length];
        writeAscii(wav, 0, "RIFF");
        writeInt(wav, 4, 36 + data.length);
        writeAscii(wav, 8, "WAVE");
        writeAscii(wav, 12, "fmt ");
        writeInt(wav, 16, 16);
        writeShort(wav, 20, 1);            // PCM
        writeShort(wav, 22, 1);            // mono
        writeInt(wav, 24, RATE);
        writeInt(wav, 28, RATE * 2);       // byte rate
        writeShort(wav, 32, 2);            // block align
        writeShort(wav, 34, 16);           // bits per sample
        writeAscii(wav, 36, "data");
        writeInt(wav, 40, data.length);
        System.arraycopy(data, 0, wav, 44, data.length);
        return Base64.encodeToString(wav, Base64.NO_WRAP);
    }

    private static void writeAscii(byte[] b, int at, String s) {
        for (int i = 0; i < s.length(); i++) b[at + i] = (byte) s.charAt(i);
    }

    private static void writeInt(byte[] b, int at, int v) {
        b[at] = (byte) v; b[at + 1] = (byte) (v >> 8); b[at + 2] = (byte) (v >> 16); b[at + 3] = (byte) (v >> 24);
    }

    private static void writeShort(byte[] b, int at, int v) {
        b[at] = (byte) v; b[at + 1] = (byte) (v >> 8);
    }
}
