package com.azri.tunely;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Satu-satunya layar asli: sisanya (home, player, library, setelan, tentang) dirender di index.html lewat WebView. */
public class MainActivity extends Activity {
    private WebView web;
    private PlaybackService svc;
    private boolean bound;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            svc = ((PlaybackService.Local) b).svc();
            bound = true;
            svc.setListener((playing, t, pos, dur) -> runOnUiThread(() -> pushState(playing, t, pos, dur)));
            js("onReady()");
        }
        @Override public void onServiceDisconnected(ComponentName n) { bound = false; svc = null; }
    };

    @SuppressWarnings("setJavaScriptEnabled")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new Bridge(), "A");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");

        startForegroundService(new Intent(this, PlaybackService.class));
        bindService(new Intent(this, PlaybackService.class), conn, 0);
        handleIntent(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); handleIntent(i); }

    private void handleIntent(Intent i) {
        if (i == null || i.getData() == null) return;
        Uri d = i.getData();
        if ("tunely".equals(d.getScheme()) && "callback".equals(d.getHost())) {
            String code = d.getQueryParameter("code");
            String err = d.getQueryParameter("error");
            if (code != null) {
                Spotify.exchangeCode(this, code, (ok, msg) -> {
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                    js("spotifyChanged()");
                });
            } else if (err != null) {
                Toast.makeText(this, "Login Spotify dibatalkan", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void js(String code) { runOnUiThread(() -> web.evaluateJavascript(code, null)); }

    private void pushState(boolean playing, Track t, int pos, int dur) {
        try {
            JSONObject o = new JSONObject().put("playing", playing).put("pos", pos).put("dur", dur)
                    .put("track", t == null ? JSONObject.NULL : t.toJson())
                    .put("shuffle", svc.isShuffle()).put("repeat", svc.getRepeat());
            js("onState(" + o.toString() + ")");
        } catch (Exception ignored) { }
    }

    @Override protected void onDestroy() {
        if (bound) unbindService(conn);
        super.onDestroy();
    }

    @Override public void onBackPressed() { js("onBack && onBack()"); }

    private boolean has(String perm) { return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED; }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { js("refresh()"); }

    private class Bridge {
        @JavascriptInterface public void ready() { js("refresh()"); }

        @JavascriptInterface public boolean hasAudioPerm() {
            String perm = Build.VERSION.SDK_INT >= 33 ? android.Manifest.permission.READ_MEDIA_AUDIO : android.Manifest.permission.READ_EXTERNAL_STORAGE;
            return has(perm);
        }

        @JavascriptInterface public void requestAudioPerm() {
            String perm = Build.VERSION.SDK_INT >= 33 ? android.Manifest.permission.READ_MEDIA_AUDIO : android.Manifest.permission.READ_EXTERNAL_STORAGE;
            runOnUiThread(() -> requestPermissions(new String[]{perm}, 1));
        }

        @JavascriptInterface public String library() {
            JSONArray a = new JSONArray();
            for (Track t : Scanner.all(MainActivity.this)) a.put(t.toJson());
            return a.toString();
        }

        // ---------------------------------------------------------- pemutaran

        @JavascriptInterface public void playQueue(String tracksJson, int startIndex, boolean shuffle) {
            if (svc == null) return;
            try {
                JSONArray a = new JSONArray(tracksJson);
                List<Track> list = new java.util.ArrayList<>();
                for (int i = 0; i < a.length(); i++) list.add(Track.fromJson(a.getJSONObject(i)));
                svc.playQueue(list, startIndex, shuffle);
            } catch (Exception ignored) { }
        }

        @JavascriptInterface public void playPause() { if (svc != null) svc.playPause(); }
        @JavascriptInterface public void next() { if (svc != null) svc.next(); }
        @JavascriptInterface public void prev() { if (svc != null) svc.prev(); }
        @JavascriptInterface public void seek(int ms) { if (svc != null) svc.seek(ms); }
        @JavascriptInterface public void setShuffle(boolean s) { if (svc != null) svc.setShuffle(s); }
        @JavascriptInterface public void setRepeat(int r) { if (svc != null) svc.setRepeat(r); }

        @JavascriptInterface public String state() {
            if (svc == null) return "null";
            try {
                Track t = svc.current();
                return new JSONObject().put("playing", svc.isPlaying()).put("pos", svc.position()).put("dur", svc.duration())
                        .put("track", t == null ? JSONObject.NULL : t.toJson())
                        .put("shuffle", svc.isShuffle()).put("repeat", svc.getRepeat()).toString();
            } catch (Exception e) { return "null"; }
        }

        @JavascriptInterface public int eqBands() { return svc == null ? 5 : svc.eqBands(); }
        @JavascriptInterface public String eqRange() {
            short[] r = svc == null ? new short[]{-1500, 1500} : svc.eqBandRange();
            try { return new JSONArray().put(r[0]).put(r[1]).toString(); } catch (Exception e) { return "[-1500,1500]"; }
        }
        @JavascriptInterface public void eqSet(int band, int level) { if (svc != null) svc.eqSet(band, level); }

        // ---------------------------------------------------------- playlist & favorit

        @JavascriptInterface public String playlists() { return Store.playlists(MainActivity.this).toString(); }
        @JavascriptInterface public void createPlaylist(String name) { Store.createPlaylist(MainActivity.this, name); }
        @JavascriptInterface public void deletePlaylist(String name) { Store.deletePlaylist(MainActivity.this, name); }
        @JavascriptInterface public void addToPlaylist(String name, long id) { Store.addToPlaylist(MainActivity.this, name, id); }
        @JavascriptInterface public void removeFromPlaylist(String name, long id) { Store.removeFromPlaylist(MainActivity.this, name, id); }
        @JavascriptInterface public String favorites() { return Store.favorites(MainActivity.this).toString(); }
        @JavascriptInterface public void toggleFavorite(long id) { Store.toggleFavorite(MainActivity.this, id); }

        // ---------------------------------------------------------- unduh dari link

        @JavascriptInterface public void downloadLink(String link, String titleHint) {
            Downloader.fetch(MainActivity.this, link, titleHint, (ok, msg) -> {
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                if (ok) js("refresh()");
            });
        }

        // ---------------------------------------------------------- lirik (LRCLIB, sama seperti Noble Launcher)

        @JavascriptInterface public void requestLyrics(String title, String artist, int durationSec) {
            new Thread(() -> {
                String j = Lyrics.get(title, artist, durationSec);
                js("onLyrics(" + j + ")");
            }).start();
        }

        // ---------------------------------------------------------- Spotify

        @JavascriptInterface public boolean spotifyConnected() { return Spotify.connected(MainActivity.this); }
        @JavascriptInterface public String spotifyUser() { return Spotify.userName(MainActivity.this); }
        @JavascriptInterface public String spotifyClientId() { return Spotify.clientId(MainActivity.this); }
        @JavascriptInterface public void spotifySetClientId(String id) { Store.setStr(MainActivity.this, "sp_client", id.trim()); }

        @JavascriptInterface public void spotifyLogin() {
            if (Spotify.clientId(MainActivity.this).isEmpty()) {
                Toast.makeText(MainActivity.this, "Isi Spotify Client ID dulu di Setelan", Toast.LENGTH_LONG).show();
                return;
            }
            runOnUiThread(() -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Spotify.buildAuthUrl(MainActivity.this)))); }
                catch (Exception e) { Toast.makeText(MainActivity.this, "Tidak ada browser untuk login", Toast.LENGTH_SHORT).show(); }
            });
        }

        @JavascriptInterface public void spotifyLogout() { Spotify.disconnect(MainActivity.this); }

        @JavascriptInterface public void spotifyPlaylists() {
            Spotify.playlists(MainActivity.this, items -> js("onSpotifyPlaylists(" + items.toString() + ")"));
        }

        @JavascriptInterface public void spotifyPlaylistTracks(String id) {
            Spotify.playlistTracks(MainActivity.this, id, list -> {
                JSONArray a = new JSONArray();
                for (Track t : list) a.put(t.toJson());
                js("onSpotifyTracks(" + JSONObject.quote(id) + ", " + a.toString() + ")");
            });
        }

        @JavascriptInterface public void spotifyTop() {
            Spotify.topTracks(MainActivity.this, list -> {
                JSONArray a = new JSONArray();
                for (Track t : list) a.put(t.toJson());
                js("onSpotifyTop(" + a.toString() + ")");
            });
            Spotify.topArtists(MainActivity.this, items -> js("onSpotifyTopArtists(" + items.toString() + ")"));
        }

        /** Cocokkan daftar lagu Spotify dengan koleksi lokal berdasar judul+artis; sisanya dianggap belum ada. */
        @JavascriptInterface public String matchLocal(String spotifyTracksJson) {
            try {
                JSONArray in = new JSONArray(spotifyTracksJson);
                List<Track> local = Scanner.all(MainActivity.this);
                java.util.Map<String, Track> byKey = new java.util.HashMap<>();
                for (Track t : local) byKey.put(t.matchKey(), t);
                JSONArray out = new JSONArray();
                for (int i = 0; i < in.length(); i++) {
                    Track want = Track.fromJson(in.getJSONObject(i));
                    Track found = byKey.get(want.matchKey());
                    JSONObject o = want.toJson();
                    o.put("found", found != null);
                    if (found != null) o.put("uri", found.uri).put("id", found.id);
                    out.put(o);
                }
                return out.toString();
            } catch (Exception e) { return "[]"; }
        }

        // ---------------------------------------------------------- Wrapped & tentang

        @JavascriptInterface public String wrapped() { return Store.wrapped(MainActivity.this).toString(); }

        @JavascriptInterface public String aboutInfo() {
            String ver = "1.0.0";
            long code = 1;
            try {
                PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                ver = pi.versionName;
                code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            } catch (Exception ignored) { }
            try {
                return new JSONObject().put("version", ver).put("build", code)
                        .put("developer", "Azri Bahtiar").put("tiktok", "realajriinii").put("telegram", "nobledevelopment").toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface public void openLink(String url) {
            runOnUiThread(() -> { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { } });
        }

        @JavascriptInterface public void toast(String msg) { Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show(); }
    }
}
