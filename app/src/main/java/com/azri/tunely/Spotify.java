package com.azri.tunely;

import android.content.Context;
import android.net.Uri;
import android.util.Base64;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Login Spotify lewat OAuth "Authorization Code + PKCE": tidak butuh client secret, cukup Client ID yang
 * dibuat sendiri gratis di developer.spotify.com/dashboard. Dipakai HANYA untuk menarik daftar lagu di
 * playlist/Top Tracks milik pengguna sendiri lewat API resmi Spotify -- bukan memutar audio Spotify.
 */
class Spotify {
    private static final String AUTH = "https://accounts.spotify.com/authorize";
    private static final String TOKEN = "https://accounts.spotify.com/api/token";
    private static final String API = "https://api.spotify.com/v1";
    static final String REDIRECT = "tunely://callback";
    static final String SCOPE = "playlist-read-private playlist-read-collaborative user-top-read user-read-email";

    private static String verifier;

    static String clientId(Context c) { return Store.str(c, "sp_client", ""); }
    static boolean connected(Context c) { return !Store.str(c, "sp_refresh", "").isEmpty(); }
    static String userName(Context c) { return Store.str(c, "sp_user", ""); }

    static String buildAuthUrl(Context c) {
        verifier = randomString(64);
        String challenge = base64Url(sha256(verifier));
        return AUTH + "?response_type=code&client_id=" + Uri.encode(clientId(c))
                + "&scope=" + Uri.encode(SCOPE) + "&redirect_uri=" + Uri.encode(REDIRECT)
                + "&code_challenge_method=S256&code_challenge=" + challenge;
    }

    interface Cb { void done(boolean ok, String message); }

    static void exchangeCode(Context c, String code, Cb cb) {
        new Thread(() -> {
            try {
                String body = "grant_type=authorization_code&code=" + Uri.encode(code)
                        + "&redirect_uri=" + Uri.encode(REDIRECT) + "&client_id=" + Uri.encode(clientId(c))
                        + "&code_verifier=" + Uri.encode(verifier == null ? "" : verifier);
                JSONObject j = post(TOKEN, body);
                if (j.has("access_token")) {
                    Store.setStr(c, "sp_access", j.getString("access_token"));
                    Store.setStr(c, "sp_refresh", j.optString("refresh_token", Store.str(c, "sp_refresh", "")));
                    Store.setNum(c, "sp_expire", (int) (System.currentTimeMillis() / 1000) + j.optInt("expires_in", 3600) - 30);
                    fetchProfile(c);
                    main(cb, true, "Terhubung ke Spotify");
                } else {
                    main(cb, false, j.optString("error_description", "Login gagal, coba lagi."));
                }
            } catch (Exception e) { main(cb, false, "Error: " + e.getMessage()); }
        }).start();
    }

    static void disconnect(Context c) {
        Store.setStr(c, "sp_access", "");
        Store.setStr(c, "sp_refresh", "");
        Store.setStr(c, "sp_user", "");
    }

    private static boolean ensureToken(Context c) {
        if (Store.str(c, "sp_refresh", "").isEmpty()) return false;
        if (System.currentTimeMillis() / 1000 < Store.num(c, "sp_expire", 0)) return true;
        try {
            String body = "grant_type=refresh_token&refresh_token=" + Uri.encode(Store.str(c, "sp_refresh", ""))
                    + "&client_id=" + Uri.encode(clientId(c));
            JSONObject j = post(TOKEN, body);
            if (!j.has("access_token")) return false;
            Store.setStr(c, "sp_access", j.getString("access_token"));
            if (j.has("refresh_token")) Store.setStr(c, "sp_refresh", j.getString("refresh_token"));
            Store.setNum(c, "sp_expire", (int) (System.currentTimeMillis() / 1000) + j.optInt("expires_in", 3600) - 30);
            return true;
        } catch (Exception e) { return false; }
    }

    private static void fetchProfile(Context c) {
        try {
            JSONObject me = get(API + "/me", Store.str(c, "sp_access", ""));
            Store.setStr(c, "sp_user", me.optString("display_name", me.optString("id", "")));
        } catch (Exception ignored) { }
    }

    interface ListCb { void done(JSONArray playlists); }

    static void playlists(Context c, ListCb cb) {
        new Thread(() -> {
            JSONArray out = new JSONArray();
            try {
                if (ensureToken(c)) {
                    JSONObject j = get(API + "/me/playlists?limit=50", Store.str(c, "sp_access", ""));
                    JSONArray items = j.optJSONArray("items");
                    if (items != null) for (int i = 0; i < items.length(); i++) out.put(items.get(i));
                }
            } catch (Exception ignored) { }
            final JSONArray r = out;
            main2(() -> cb.done(r));
        }).start();
    }

    interface TracksCb { void done(List<Track> tracks); }

    static void playlistTracks(Context c, String playlistId, TracksCb cb) {
        new Thread(() -> {
            List<Track> out = new ArrayList<>();
            try {
                if (ensureToken(c)) {
                    String url = API + "/playlists/" + playlistId + "/tracks?limit=100";
                    while (url != null) {
                        JSONObject j = get(url, Store.str(c, "sp_access", ""));
                        JSONArray items = j.optJSONArray("items");
                        if (items != null) for (int i = 0; i < items.length(); i++) {
                            JSONObject it = items.optJSONObject(i);
                            JSONObject tr = it == null ? null : it.optJSONObject("track");
                            if (tr == null) continue;
                            out.add(fromSpotify(tr));
                        }
                        url = j.isNull("next") ? null : j.optString("next", null);
                    }
                }
            } catch (Exception ignored) { }
            final List<Track> r = out;
            main2(() -> cb.done(r));
        }).start();
    }

    static void topTracks(Context c, TracksCb cb) {
        new Thread(() -> {
            List<Track> out = new ArrayList<>();
            try {
                if (ensureToken(c)) {
                    JSONObject j = get(API + "/me/top/tracks?time_range=short_term&limit=20", Store.str(c, "sp_access", ""));
                    JSONArray items = j.optJSONArray("items");
                    if (items != null) for (int i = 0; i < items.length(); i++) out.add(fromSpotify(items.optJSONObject(i)));
                }
            } catch (Exception ignored) { }
            final List<Track> r = out;
            main2(() -> cb.done(r));
        }).start();
    }

    static void topArtists(Context c, ListCb cb) {
        new Thread(() -> {
            JSONArray out = new JSONArray();
            try {
                if (ensureToken(c)) {
                    JSONObject j = get(API + "/me/top/artists?time_range=short_term&limit=10", Store.str(c, "sp_access", ""));
                    JSONArray items = j.optJSONArray("items");
                    if (items != null) for (int i = 0; i < items.length(); i++) out.put(items.get(i));
                }
            } catch (Exception ignored) { }
            final JSONArray r = out;
            main2(() -> cb.done(r));
        }).start();
    }

    private static Track fromSpotify(JSONObject tr) {
        Track t = new Track();
        if (tr == null) return t;
        t.title = tr.optString("name", "");
        JSONArray artists = tr.optJSONArray("artists");
        if (artists != null && artists.length() > 0) t.artist = artists.optJSONObject(0).optString("name", "");
        JSONObject album = tr.optJSONObject("album");
        if (album != null) {
            t.album = album.optString("name", "");
            JSONArray imgs = album.optJSONArray("images");
            if (imgs != null && imgs.length() > 0) t.art = imgs.optJSONObject(0).optString("url", "");
        }
        t.duration = tr.optLong("duration_ms", 0);
        return t;
    }

    // ---------------------------------------------------------------- HTTP + PKCE util

    private static JSONObject get(String url, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setConnectTimeout(12000);
        c.setReadTimeout(15000);
        return readJson(c);
    }

    private static JSONObject post(String url, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        c.setConnectTimeout(12000);
        c.setReadTimeout(15000);
        OutputStream o = c.getOutputStream();
        o.write(body.getBytes(StandardCharsets.UTF_8));
        o.close();
        return readJson(c);
    }

    private static JSONObject readJson(HttpURLConnection c) throws Exception {
        InputStream in;
        try { in = c.getInputStream(); } catch (Exception e) { in = c.getErrorStream(); }
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while (in != null && (n = in.read(buf)) > 0) bo.write(buf, 0, n);
        if (in != null) in.close();
        c.disconnect();
        String s = bo.toString("UTF-8");
        return s.trim().isEmpty() ? new JSONObject() : new JSONObject(s);
    }

    private static String randomString(int len) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < len; i++) b.append(abc.charAt(r.nextInt(abc.length())));
        return b.toString();
    }

    private static byte[] sha256(String s) {
        try { return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)); }
        catch (Exception e) { return new byte[32]; }
    }

    private static String base64Url(byte[] b) {
        return Base64.encodeToString(b, Base64.NO_WRAP | Base64.NO_PADDING | Base64.URL_SAFE);
    }

    private static void main(Cb cb, boolean ok, String msg) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> cb.done(ok, msg));
    }

    private static void main2(Runnable r) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(r);
    }
}
