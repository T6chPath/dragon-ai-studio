package com.dragon.aistudio;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.HttpURLConnection;
import java.net.URL;

/**
 * DRAGON AI Studio for Android: a remote for the studio running on your computer.
 * 1. Connect screen: the computer's Wi-Fi address and the pairing code it shows.
 * 2. The full studio in a WebView, with the phone's microphone (push-to-talk) and
 *    Android text-to-speech exposed to it as window.DragonNative.
 * The AI, speech recognition and your projects stay on your computer.
 */
public class MainActivity extends Activity {
    private static final int REQ_MIC = 1;
    private static final int REQ_FILE = 2;
    private static final int REQ_STORAGE = 3;
    private static final int BG = 0xFF14110F;
    private static final int SURFACE = 0xFF1F1A17;
    private static final int BORDER = 0xFF3A302A;
    private static final int TEXT = 0xFFF3ECE6;
    private static final int MUTED = 0xFFBFB2A7;
    private static final int ACCENT = 0xFFEA580C;
    private static final int ERROR = 0xFFFCA5A5;

    private SharedPreferences prefs;
    private WebView web;
    private NativeBridge bridge;
    private ValueCallback<Uri[]> fileCallback;
    private String pendingDownload;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("dragon", Context.MODE_PRIVATE);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        String server = serverAddress();
        if (server.isEmpty()) showConnect(null);
        else connect(server, null);
    }

    String serverAddress() { return prefs.getString("server", ""); }

    // ------------------------------------------------------------------ connect screen

    void showConnect(String error) {
        destroyWeb();
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(24);
        box.setPadding(pad, dp(48), pad, pad);
        scroll.addView(box, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = text("🐉 DRAGON AI Studio", 26, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(title);
        TextView sub = text("Voice-controlled AI app builder. The AI runs on your computer; this phone is your screen, microphone and speaker.", 15, MUTED);
        sub.setPadding(0, dp(8), 0, dp(20));
        box.addView(sub);

        TextView steps = text("On your computer:\n1. Start DRAGON-AI-Studio.exe (or npm run lan).\n2. Choose 2 — “this computer + the DRAGON phone app”.\n3. Type the address and pairing code it shows here.\nPhone and computer must be on the same Wi-Fi.", 14, TEXT);
        steps.setLineSpacing(0, 1.2f);
        steps.setBackground(rounded(SURFACE, BORDER, 12));
        steps.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.addView(steps, full());

        box.addView(label("Computer address"));
        final EditText address = input("192.168.1.5:4310", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(serverAddress());
        box.addView(address, full());

        box.addView(label("Pairing code"));
        final EditText code = input("ABCD2345", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setTypeface(Typeface.MONOSPACE);
        code.setImeOptions(EditorInfo.IME_ACTION_GO);
        box.addView(code, full());

        final TextView err = text(error == null ? "" : error, 14, ERROR);
        err.setPadding(0, dp(10), 0, 0);
        box.addView(err);

        Button go = new Button(this);
        go.setText("Connect");
        go.setAllCaps(false);
        go.setTextColor(Color.WHITE);
        go.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        go.setBackground(rounded(ACCENT, ACCENT, 12));
        LinearLayout.LayoutParams lp = full();
        lp.topMargin = dp(18);
        lp.height = dp(52);
        box.addView(go, lp);

        final ProgressBar spin = new ProgressBar(this);
        spin.setVisibility(View.GONE);
        box.addView(spin);

        TextView privacy = text("Your voice is sent only to your own computer, where whisper.cpp turns it into text. Nothing goes to the internet.", 12, MUTED);
        privacy.setPadding(0, dp(24), 0, 0);
        box.addView(privacy);

        View.OnClickListener submit = v -> {
            String addr = normalizeAddress(address.getText().toString());
            if (addr == null) { err.setText("Enter the address shown on your computer, e.g. 192.168.1.5:4310"); return; }
            String c = code.getText().toString().replaceAll("[\\s-]", "").toUpperCase();
            go.setEnabled(false);
            spin.setVisibility(View.VISIBLE);
            err.setText("");
            prefs.edit().putString("server", addr).apply();
            connect(addr, c.isEmpty() ? null : c);
        };
        go.setOnClickListener(submit);
        code.setOnEditorActionListener((v, actionId, event) -> { submit.onClick(v); return true; });
        setContentView(scroll);
    }

    /** "http://192.168.1.5:4310/" → "192.168.1.5:4310"; adds the default port. */
    static String normalizeAddress(String raw) {
        String a = raw.trim().replaceFirst("^(?i)https?://", "");
        int slash = a.indexOf('/');
        if (slash >= 0) a = a.substring(0, slash);
        if (a.isEmpty() || !a.matches("[A-Za-z0-9.\\-]+(:\\d{1,5})?")) return null;
        if (!a.contains(":")) a = a + ":4310";
        return a;
    }

    /** Check the computer is reachable, then open the studio (pairing first if a code is given). */
    void connect(final String addr, final String code) {
        new Thread(() -> {
            String problem = null;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("http://" + addr + "/api/status").openConnection();
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                c.getResponseCode(); // 200, or 401 before pairing: both mean DRAGON answered
                c.disconnect();
            } catch (Exception e) {
                problem = "Can't reach DRAGON at " + addr + ".\n• Is DRAGON running on the computer with option 2 (phone app)?\n• Are both on the same Wi-Fi?\n• On Windows, allow Node.js through the firewall (Private networks).";
            }
            final String p = problem;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (p != null) showConnect(p);
                else showStudio(addr, code);
            });
        }, "dragon-connect").start();
    }

    // ------------------------------------------------------------------ studio

    private void showStudio(final String addr, String code) {
        destroyWeb();
        web = new WebView(this);
        web.setBackgroundColor(BG);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setSupportMultipleWindows(false);
        s.setUserAgentString(s.getUserAgentString() + " DragonApp/3.0");
        CookieManager.getInstance().setAcceptCookie(true);
        bridge = new NativeBridge(this);
        web.addJavascriptInterface(bridge, "DragonNative");

        final String origin = "http://" + addr;
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if (("http".equals(u.getScheme()) || "https".equals(u.getScheme())) && addr.equalsIgnoreCase(u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : ""))) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) { }
                return true; // other sites open in the phone's browser
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) showConnect("Lost the connection to DRAGON at " + addr + " (" + error.getDescription() + "). Is it still running?");
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                request.deny(); // the microphone is handled natively (DragonNative)
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });
        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, length) -> download(url, userAgent, contentDisposition, mimeType));
        setContentView(web);
        web.loadUrl(code != null ? origin + "/?token=" + Uri.encode(code) : origin + "/");
    }

    private void download(String url, String userAgent, String disposition, String mime) {
        if (android.os.Build.VERSION.SDK_INT <= 28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingDownload = url;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        try {
            String name = URLUtil.guessFileName(url, disposition, mime);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url));
            r.addRequestHeader("User-Agent", userAgent);
            r.setTitle(name);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
            Toast.makeText(this, "Downloading " + name, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException e) {
            Toast.makeText(this, "Download failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ permissions & results

    void requestMicPermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_MIC) {
            Toast.makeText(this, granted ? "Microphone allowed — hold 🎙 to speak" : "DRAGON needs the microphone for voice commands. You can allow it in Settings → Apps → DRAGON AI → Permissions.", Toast.LENGTH_LONG).show();
        } else if (requestCode == REQ_STORAGE && granted && pendingDownload != null && web != null) {
            String u = pendingDownload;
            pendingDownload = null;
            download(u, web.getSettings().getUserAgentString(), null, "application/json");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            fileCallback = null;
        }
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); // builds take a while
        if (web != null) web.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (bridge != null) bridge.pause();
        if (web != null) web.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onDestroy() {
        destroyWeb();
        super.onDestroy();
    }

    private void destroyWeb() {
        if (bridge != null) { bridge.release(); bridge = null; }
        if (web != null) {
            web.removeJavascriptInterface("DragonNative");
            web.stopLoading();
            web.destroy();
            web = null;
        }
    }

    // ------------------------------------------------------------------ small UI helpers

    private int dp(int v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 14, MUTED);
        t.setPadding(0, dp(18), 0, dp(6));
        return t;
    }

    private EditText input(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0xFF7A6E66);
        e.setTextColor(TEXT);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setBackground(rounded(BG, BORDER, 10));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        return e;
    }

    private GradientDrawable rounded(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        g.setStroke(dp(1), stroke);
        return g;
    }

    private LinearLayout.LayoutParams full() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
