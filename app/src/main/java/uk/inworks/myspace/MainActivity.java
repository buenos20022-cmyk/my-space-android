package uk.inworks.myspace;

// Recovered 30.11.2026 from my-space.apk 1.4 (code 5) with jadx 1.5.7 and
// rewritten as readable source. Behaviour is kept 1:1 with the APK.

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import com.google.firebase.messaging.FirebaseMessaging;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    static final String EXTRA_URL = "uk.inworks.myspace.URL";
    private static final String HOME = "https://my.inworks.uk/";
    private static final String HOST = "my.inworks.uk";
    private static final String PREFS = "myspace_push";
    private static final int FILE_REQUEST = 10;
    private static final int WEB_PERMISSION_REQUEST = 11;
    private static final int PUSH_PERMISSION_REQUEST = 12;
    private static final int STORAGE_PERMISSION_REQUEST = 13;
    private static final String GALLERY_DIR = "My Space";
    /** Last committed page URL; read from the JS bridge thread, where webView.getUrl() is not allowed. */
    private volatile String pageUrl;
    private static WeakReference<MainActivity> current = new WeakReference<>(null);

    private WebView webView;
    private ProgressBar progress;
    private ValueCallback<Uri[]> fileCallback;
    private PermissionRequest pendingWebPermission;
    private String[] pendingWebResources;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private String pushToken;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(8, 97, 72));
        getWindow().setNavigationBarColor(Color.rgb(8, 97, 72));

        FrameLayout root = new FrameLayout(this);
        webView = new WebView(this);
        root.addView(webView, new FrameLayout.LayoutParams(-1, -1));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        root.addView(progress, new FrameLayout.LayoutParams(-1, dp(3)));
        setContentView(root);

        configureWebView();
        current = new WeakReference<>(this);
        pushToken = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("token", null);

        if (savedInstanceState == null) {
            webView.loadUrl(startUrl(getIntent()));
        } else {
            webView.restoreState(savedInstanceState);
        }
        if (notificationsAllowed()) {
            fetchPushToken();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasExtra(EXTRA_URL) || intent.getData() != null) {
            webView.loadUrl(startUrl(intent));
        }
    }

    private String startUrl(Intent intent) {
        if (intent == null) {
            return HOME;
        }
        if (intent.hasExtra(EXTRA_URL)) {
            return safeUrl(intent.getStringExtra(EXTRA_URL));
        }
        Uri data = intent.getData();
        if (data == null || !isMySpace(data) || !"https".equalsIgnoreCase(data.getScheme())) {
            return HOME;
        }
        return data.toString();
    }

    /** Only same-site paths or https://my.inworks.uk URLs; everything else goes home. */
    static String safeUrl(String url) {
        if (url == null || url.isEmpty()) {
            return "https://my.inworks.uk/my/notifications";
        }
        if (url.startsWith("/") && !url.startsWith("//")) {
            return HOME + url.substring(1);
        }
        Uri uri = Uri.parse(url);
        boolean ok = "https".equalsIgnoreCase(uri.getScheme()) && HOST.equalsIgnoreCase(uri.getHost());
        return ok ? url : HOME;
    }

    private boolean onMySpacePage() {
        String url = webView == null ? null : webView.getUrl();
        if (url == null) {
            return false;
        }
        Uri uri = Uri.parse(url);
        return "https".equalsIgnoreCase(uri.getScheme()) && isMySpace(uri);
    }

    private boolean notificationsAllowed() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        return nm == null || Build.VERSION.SDK_INT < 24 || nm.areNotificationsEnabled();
    }

    private String pushState() {
        if (notificationsAllowed()) {
            return "granted";
        }
        if (Build.VERSION.SDK_INT >= 33
                && getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("asked", false)
                && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            return "denied";
        }
        return "default";
    }

    private void fetchPushToken() {
        try {
            FirebaseMessaging.getInstance().getToken().addOnSuccessListener(MainActivity::onPushToken);
        } catch (Exception ignored) {
        }
    }

    static void onPushToken(String token) {
        MainActivity activity = current.get();
        if (activity == null || token == null) {
            return;
        }
        activity.runOnUiThread(() -> {
            activity.pushToken = token;
            activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("token", token).apply();
            activity.sendTokenToPage();
        });
    }

    private void sendTokenToPage() {
        if (pushToken != null && onMySpacePage() && notificationsAllowed()) {
            String token = pushToken.replaceAll("[^A-Za-z0-9:_\\-]", "");
            webView.evaluateJavascript(
                    "window.dispatchEvent(new CustomEvent('myspace:fcm-token',{detail:{token:'" + token + "'}}))",
                    null);
        }
    }

    private void sendPushStateToPage() {
        if (onMySpacePage()) {
            webView.evaluateJavascript(
                    "window.dispatchEvent(new CustomEvent('myspace:push-state',{detail:{state:'" + pushState() + "'}}))",
                    null);
        }
    }

    /** One photo/video being written to the gallery in chunks from the page. */
    private static final class GalleryWrite {
        Uri uri;          // MediaStore entry (Android 10+)
        File file;        // plain file (Android 6–9)
        OutputStream out;
        String mime;
    }

    private final java.util.Map<String, GalleryWrite> galleryWrites =
            java.util.Collections.synchronizedMap(new java.util.HashMap<>());
    private int galleryCounter;
    private boolean storageAsked;

    private boolean pageIsMySpace() {
        String url = pageUrl;
        if (url == null) {
            return false;
        }
        Uri uri = Uri.parse(url);
        return "https".equalsIgnoreCase(uri.getScheme()) && isMySpace(uri);
    }

    private static String galleryName(String name, String mime) {
        String clean = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_").trim();
        if (clean.isEmpty() || clean.startsWith(".")) {
            clean = "MySpace-" + System.currentTimeMillis();
        }
        if (clean.length() > 120) {
            clean = clean.substring(clean.length() - 120);
        }
        if (clean.indexOf('.') < 0) {
            String ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
            clean += "." + (ext != null ? ext : (mime.startsWith("video/") ? "mp4" : "jpg"));
        }
        return clean;
    }

    private String galleryBegin(String mime, String name) {
        if (!pageIsMySpace() || mime == null) {
            return "";
        }
        mime = mime.toLowerCase(java.util.Locale.ROOT).split(";")[0].trim();
        boolean video = mime.startsWith("video/");
        if (!video && !mime.startsWith("image/")) {
            return "";
        }
        String fileName = galleryName(name, mime);
        GalleryWrite w = new GalleryWrite();
        w.mime = mime;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver resolver = getContentResolver();
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        (video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES) + "/" + GALLERY_DIR);
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri collection = video
                        ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                w.uri = resolver.insert(collection, v);
                if (w.uri == null) {
                    return "";
                }
                w.out = resolver.openOutputStream(w.uri);
            } else {
                if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    if (!storageAsked) {
                        storageAsked = true;
                        runOnUiThread(() -> requestPermissions(
                                new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, STORAGE_PERMISSION_REQUEST));
                    }
                    return "";
                }
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES), GALLERY_DIR);
                if (!dir.isDirectory() && !dir.mkdirs()) {
                    return "";
                }
                File f = new File(dir, fileName);
                String base = fileName.contains(".") ? fileName.substring(0, fileName.lastIndexOf('.')) : fileName;
                String ext = fileName.contains(".") ? fileName.substring(fileName.lastIndexOf('.')) : "";
                for (int i = 1; f.exists() && i < 1000; i++) {
                    f = new File(dir, base + " (" + i + ")" + ext);
                }
                w.file = f;
                w.out = new FileOutputStream(f);
            }
        } catch (Exception e) {
            galleryDiscard(w);
            return "";
        }
        if (w.out == null) {
            galleryDiscard(w);
            return "";
        }
        String token;
        synchronized (galleryWrites) {
            token = "g" + (++galleryCounter);
            galleryWrites.put(token, w);
        }
        return token;
    }

    private void galleryDiscard(GalleryWrite w) {
        try {
            if (w.out != null) {
                w.out.close();
            }
        } catch (Exception ignored) {
        }
        try {
            if (w.uri != null) {
                getContentResolver().delete(w.uri, null, null);
            }
            if (w.file != null) {
                //noinspection ResultOfMethodCallIgnored
                w.file.delete();
            }
        } catch (Exception ignored) {
        }
    }

    private boolean galleryAppend(String token, String base64) {
        GalleryWrite w = token == null ? null : galleryWrites.get(token);
        if (w == null || base64 == null) {
            return false;
        }
        try {
            w.out.write(Base64.decode(base64, Base64.DEFAULT));
            return true;
        } catch (Exception e) {
            galleryWrites.remove(token);
            galleryDiscard(w);
            return false;
        }
    }

    private String galleryEnd(String token, boolean ok) {
        GalleryWrite w = token == null ? null : galleryWrites.remove(token);
        if (w == null) {
            return "";
        }
        if (!ok) {
            galleryDiscard(w);
            return "";
        }
        try {
            w.out.close();
            w.out = null;
            if (w.uri != null) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(w.uri, v, null, null);
                return w.uri.toString();
            }
            MediaScannerConnection.scanFile(getApplicationContext(),
                    new String[]{w.file.getAbsolutePath()}, new String[]{w.mime}, null);
            return Uri.fromFile(w.file).toString();
        } catch (Exception e) {
            galleryDiscard(w);
            return "";
        }
    }

    /**
     * JS bridge window.MySpaceApp: notifications and saving received photos/videos to the gallery.
     * Acts only on https://my.inworks.uk pages.
     */
    private class PushBridge {
        /** Starts a gallery file; returns a token or "" when not allowed. */
        @JavascriptInterface
        public String galleryBegin(String mime, String name) {
            return MainActivity.this.galleryBegin(mime, name);
        }

        /** Appends one base64 chunk (keep chunks around 1 MB). */
        @JavascriptInterface
        public boolean galleryAppend(String token, String base64) {
            return MainActivity.this.galleryAppend(token, base64);
        }

        /** Finishes (ok=true) or cancels the file; returns its content URI or "". */
        @JavascriptInterface
        public String galleryEnd(String token, boolean ok) {
            return MainActivity.this.galleryEnd(token, ok);
        }

        @JavascriptInterface
        public String state() {
            return pushState();
        }

        @JavascriptInterface
        public void enable() {
            runOnUiThread(() -> {
                if (!onMySpacePage()) {
                    return;
                }
                MySpaceMessagingService.ensureChannel(MainActivity.this);
                boolean mustAsk = Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        && !"denied".equals(pushState());
                if (mustAsk) {
                    getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("asked", true).apply();
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, PUSH_PERMISSION_REQUEST);
                } else if (notificationsAllowed()) {
                    fetchPushToken();
                    sendPushStateToPage();
                } else {
                    openNotificationSettings();
                }
            });
        }
    }

    private void openNotificationSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, R.string.push_permission_denied, Toast.LENGTH_LONG).show();
        }
    }

    private void configureWebView() {
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setUserAgentString(s.getUserAgentString() + " MySpaceAndroid/" + BuildConfig.VERSION_NAME);
        webView.addJavascriptInterface(new PushBridge(), "MySpaceApp");
        if (Build.VERSION.SDK_INT >= 26) {
            s.setSafeBrowsingEnabled(true);
        }
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                pageUrl = url;
                progress.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageUrl = view.getUrl();
                progress.setVisibility(View.GONE);
                CookieManager.getInstance().flush();
                sendTokenToPage();
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                pageUrl = url;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUri(request.getUrl());
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUri(Uri.parse(url));
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) {
                    fileCallback.onReceiveValue(null);
                }
                fileCallback = callback;
                Intent intent = params.createIntent();
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                try {
                    startActivityForResult(intent, FILE_REQUEST);
                    return true;
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    Toast.makeText(MainActivity.this, R.string.no_app, Toast.LENGTH_SHORT).show();
                    return false;
                }
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> requestWebPermissions(request));
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingWebPermission == request) {
                    pendingWebPermission = null;
                    pendingWebResources = null;
                }
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                callback.invoke(origin, false, false);
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customViewCallback = callback;
                webView.setVisibility(View.GONE);
                ((FrameLayout) webView.getParent()).addView(view, new FrameLayout.LayoutParams(-1, -1));
            }

            @Override
            public void onHideCustomView() {
                hideFullscreenVideo();
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            try {
                DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
                request.setMimeType(mimeType);
                request.addRequestHeader("User-Agent", userAgent);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) {
                    request.addRequestHeader("Cookie", cookie);
                }
                String name = URLUtil.guessFileName(url, contentDisposition, mimeType);
                request.setTitle(name);
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(request);
                Toast.makeText(MainActivity.this, R.string.download_started, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                openExternal(Uri.parse(url));
            }
        });
    }

    private boolean handleUri(Uri uri) {
        String scheme = uri.getScheme();
        if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
            return false;
        }
        if ("intent".equalsIgnoreCase(scheme)) {
            try {
                startActivity(Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME));
            } catch (Exception e) {
                Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        openExternal(uri);
        return true;
    }

    private boolean isMySpace(Uri uri) {
        return HOST.equalsIgnoreCase(uri.getHost());
    }

    private void openExternal(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show();
        }
    }

    /** Camera/microphone for WebView only for https my.inworks.uk / inworks.uk. */
    private void requestWebPermissions(PermissionRequest request) {
        if (!isTrustedCaptureOrigin(request.getOrigin())) {
            request.deny();
            return;
        }
        List<String> resources = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String r : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) {
                resources.add(r);
                if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    missing.add(Manifest.permission.CAMERA);
                }
            }
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) {
                resources.add(r);
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    missing.add(Manifest.permission.RECORD_AUDIO);
                }
            }
        }
        if (resources.isEmpty()) {
            request.deny();
            return;
        }
        String[] granted = resources.toArray(new String[0]);
        if (missing.isEmpty()) {
            request.grant(granted);
            return;
        }
        if (pendingWebPermission != null && pendingWebPermission != request) {
            pendingWebPermission.deny();
        }
        pendingWebPermission = request;
        pendingWebResources = granted;
        requestPermissions(missing.toArray(new String[0]), WEB_PERMISSION_REQUEST);
    }

    private boolean isTrustedCaptureOrigin(Uri origin) {
        if (origin == null || !"https".equalsIgnoreCase(origin.getScheme())) {
            return false;
        }
        String host = origin.getHost();
        return HOST.equalsIgnoreCase(host) || "inworks.uk".equalsIgnoreCase(host);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == PUSH_PERMISSION_REQUEST) {
            if (notificationsAllowed()) {
                fetchPushToken();
            } else {
                Toast.makeText(this, R.string.push_permission_denied, Toast.LENGTH_LONG).show();
            }
            sendPushStateToPage();
            return;
        }
        if (requestCode != WEB_PERMISSION_REQUEST || pendingWebPermission == null) {
            return;
        }
        boolean all = true;
        for (int r : results) {
            all &= r == PackageManager.PERMISSION_GRANTED;
        }
        if (all && pendingWebResources != null) {
            pendingWebPermission.grant(pendingWebResources);
        } else {
            pendingWebPermission.deny();
            Toast.makeText(this, R.string.microphone_permission_denied, Toast.LENGTH_LONG).show();
        }
        pendingWebPermission = null;
        pendingWebResources = null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != FILE_REQUEST || fileCallback == null) {
            return;
        }
        fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
        fileCallback = null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
    }

    /**
     * Lets WebView pause animations while the app is hidden, but never during a call:
     * WebRTC switches audio to MODE_IN_COMMUNICATION, and then the page must keep running.
     */
    @Override
    protected void onPause() {
        AudioManager audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        boolean inCall = audio != null && audio.getMode() == AudioManager.MODE_IN_COMMUNICATION;
        if (webView != null && !inCall && customView == null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        webView.saveState(outState);
        super.onSaveInstanceState(outState);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (customView != null) {
            hideFullscreenVideo();
        } else if (webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (current.get() == this) {
            current = new WeakReference<>(null);
        }
        if (pendingWebPermission != null) {
            pendingWebPermission.deny();
            pendingWebPermission = null;
            pendingWebResources = null;
        }
        synchronized (galleryWrites) {
            for (GalleryWrite w : galleryWrites.values()) {
                galleryDiscard(w);
            }
            galleryWrites.clear();
        }
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void hideFullscreenVideo() {
        if (customView == null) {
            return;
        }
        ((FrameLayout) webView.getParent()).removeView(customView);
        customView = null;
        webView.setVisibility(View.VISIBLE);
        if (customViewCallback != null) {
            customViewCallback.onCustomViewHidden();
        }
        customViewCallback = null;
    }
}
