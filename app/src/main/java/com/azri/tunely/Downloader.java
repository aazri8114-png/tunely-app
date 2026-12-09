package com.azri.tunely;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Ambil audio dari link TikTok/YouTube/Instagram lewat API all-in-one downloader, lalu simpan ke Music/Tunely
 * supaya langsung muncul di koleksi lokal. Sama persis pola "unduh" yang sudah terbukti jalan di Noble,
 * termasuk perbaikan supaya tidak salah ambil gambar sampul.
 */
class Downloader {
    interface Cb { void done(boolean ok, String message); }

    private static final Set<String> SKIP_URL_KEYS = new HashSet<>(Arrays.asList(
            "cover", "covers", "thumb", "thumbnail", "thumbnails", "poster", "preview", "icon", "avatar",
            "images", "image", "photo", "photos", "picture", "pictures"));

    static void fetch(Context ctx, String link, String titleHint, Cb cb) {
        new Thread(() -> {
            try {
                String api = "https://api.nexadev.my.id/api/aio?url=" + Uri.encode(link.trim());
                JSONObject j = getJson(api);
                String url = findUrl(j);
                if (url == null) { post(cb, false, "Link tidak bisa diproses. Coba link lain atau pastikan video publik."); return; }
                String title = titleHint;
                if (title == null || title.trim().isEmpty()) {
                    JSONObject r = j.optJSONObject("result");
                    title = (r != null ? r.optString("title", "") : j.optString("title", ""));
                    if (title.isEmpty()) title = "Lagu " + System.currentTimeMillis() % 100000;
                }
                title = title.replaceAll("[\\\\/:*?\"<>|]", " ").trim();
                byte[] data = download(url);
                if (data == null || data.length < 2000) { post(cb, false, "Berkas gagal diunduh (kosong atau terlalu kecil)."); return; }
                boolean saved = save(ctx, title, data);
                post(cb, saved, saved ? "Tersimpan sebagai \"" + title + "\"" : "Gagal menyimpan ke penyimpanan HP.");
            } catch (Exception e) {
                post(cb, false, "Error: " + e.getMessage());
            }
        }).start();
    }

    private static void post(Cb cb, boolean ok, String msg) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> cb.done(ok, msg));
    }

    private static JSONObject getJson(String api) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(api).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0");
        BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        r.close();
        c.disconnect();
        return new JSONObject(sb.toString());
    }

    private static byte[] download(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(300000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0");
        InputStream in = c.getInputStream();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        c.disconnect();
        return out.toByteArray();
    }

    private static boolean save(Context ctx, String title, byte[] data) {
        try {
            String name = title + ".mp3";
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(android.provider.MediaStore.Audio.Media.DISPLAY_NAME, name);
                v.put(android.provider.MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg");
                v.put(android.provider.MediaStore.Audio.Media.RELATIVE_PATH, "Music/Tunely");
                v.put(android.provider.MediaStore.Audio.Media.IS_MUSIC, 1);
                Uri u = ctx.getContentResolver().insert(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v);
                if (u == null) return false;
                OutputStream o = ctx.getContentResolver().openOutputStream(u);
                o.write(data);
                o.close();
            } else {
                java.io.File d = new java.io.File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Tunely");
                d.mkdirs();
                java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(d, name));
                o.write(data);
                o.close();
                ctx.sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_MEDIA_SCANNER_SCAN_FILE,
                        Uri.fromFile(new java.io.File(d, name))));
            }
            return true;
        } catch (Exception e) { return false; }
    }

    // ---------------------------------------------------------------- pencarian link, dengan perbaikan anti-salah-ambil-sampul

    private static String findUrl(Object j) {
        if (j instanceof JSONObject) {
            JSONObject o = (JSONObject) j;
            for (String key : new String[]{"nowm", "no_watermark", "nowatermark", "hdplay", "playAddr", "play",
                    "video_hd", "video_sd", "videoUrl", "video", "hd", "sd", "wmplay", "watermark",
                    "url", "download", "dl_url", "link", "media", "result", "audio", "data"}) {
                if (o.has(key)) {
                    String s = findUrl(o.opt(key));
                    if (s != null) return s;
                }
            }
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String key = it.next();
                if (SKIP_URL_KEYS.contains(key.toLowerCase(Locale.ROOT))) continue;
                String s = findUrl(o.opt(key));
                if (s != null) return s;
            }
        } else if (j instanceof JSONArray) {
            JSONArray a = (JSONArray) j;
            for (int i = 0; i < a.length(); i++) {
                String s = findUrl(a.opt(i));
                if (s != null) return s;
            }
        } else if (j instanceof String) {
            String s = (String) j;
            if (s.startsWith("http://") || s.startsWith("https://")) return s;
        }
        return null;
    }
}
