package com.dragon.aistudio;

import android.Manifest;
import android.content.pm.PackageManager;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * window.DragonNative inside the studio page. The studio's voice.js uses it to record
 * with the phone microphone (push-to-talk) and to speak replies with Android voices.
 * Methods run on WebView's JavaBridge thread.
 */
final class NativeBridge {
    private static final Pattern DEVANAGARI = Pattern.compile("[\\u0900-\\u097F]");
    private static final Pattern SENTENCES = Pattern.compile("[^.!?\\u0964\\n]{1,400}[.!?\\u0964]?");

    private final MainActivity activity;
    private final WavRecorder recorder = new WavRecorder();
    private TextToSpeech tts;
    private volatile boolean ttsReady;

    NativeBridge(MainActivity activity) {
        this.activity = activity;
        tts = new TextToSpeech(activity.getApplicationContext(), status -> ttsReady = status == TextToSpeech.SUCCESS);
    }

    // ---------------------------------------------------------------- microphone

    @JavascriptInterface
    public String version() { return "1"; }

    @JavascriptInterface
    public String micPermission() {
        return activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED ? "granted" : "prompt";
    }

    @JavascriptInterface
    public void requestMic() { activity.runOnUiThread(activity::requestMicPermission); }

    /** @return "" when recording started, "permission" when the user must allow the mic, or an error message. */
    @JavascriptInterface
    public String startRecording() {
        if (!"granted".equals(micPermission())) {
            requestMic();
            return "permission";
        }
        stopSpeaking(); // don't record DRAGON's own voice
        String err = recorder.start();
        if ("permission".equals(err)) requestMic();
        return err == null ? "" : err;
    }

    @JavascriptInterface
    public String stopRecording() { return recorder.stop(); }

    @JavascriptInterface
    public String peekRecording() { return recorder.peek(); }

    @JavascriptInterface
    public double level() { return recorder.level(); }

    // ---------------------------------------------------------------- speech

    @JavascriptInterface
    public void speak(String text, double rate, double pitch) {
        if (text == null || text.trim().isEmpty() || tts == null || !ttsReady) return;
        boolean hindi = DEVANAGARI.matcher(text).find();
        Locale want = hindi ? Locale.forLanguageTag("hi-IN") : Locale.forLanguageTag("en-IN");
        if (tts.isLanguageAvailable(want) < TextToSpeech.LANG_AVAILABLE) want = hindi ? Locale.forLanguageTag("hi") : Locale.US;
        tts.setLanguage(want);
        tts.setSpeechRate((float) Math.max(0.5, Math.min(2.0, rate)));
        tts.setPitch((float) Math.max(0.5, Math.min(2.0, pitch)));
        List<String> parts = new ArrayList<>();
        Matcher m = SENTENCES.matcher(text);
        while (m.find()) {
            String p = m.group().trim();
            if (!p.isEmpty()) parts.add(p);
        }
        if (parts.isEmpty()) parts.add(text);
        int i = 0;
        for (String p : parts) {
            tts.speak(p, i == 0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, "dragon-" + (i++));
        }
    }

    @JavascriptInterface
    public void stopSpeaking() {
        if (tts != null) tts.stop();
    }

    // ---------------------------------------------------------------- app

    @JavascriptInterface
    public void changeServer() { activity.runOnUiThread(() -> activity.showConnect(null)); }

    @JavascriptInterface
    public String serverAddress() { return activity.serverAddress(); }

    /** Called when the app goes to the background or closes. */
    void pause() {
        if (recorder.isRecording()) recorder.stop();
        stopSpeaking();
    }

    void release() {
        pause();
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
    }
}
