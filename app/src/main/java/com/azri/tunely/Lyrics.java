package com.azri.tunely;

import android.net.Uri;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Ambil lirik berjalan dari LRCLIB (gratis, tanpa API key). Dipanggil dari thread IO lewat WebView bridge. */
class Lyrics {
    private static final Pattern LINE = Pattern.compile("\\[(\\d{2}):(\\d{2})\\.(\\d{2,3})](.*)");

    /** @return JSON array [{"t":detik,"text":"..."}] kalau ketemu sinkron, atau "[]" kalau tidak ada sama sekali. */
    static String get(String title, String artist, int durationSec) {
        try {
            String url = "https://lrclib.net/api/get?track_name=" + Uri.encode(title) + "&artist_name=" + Uri.encode(artist)
                    + (durationSec > 0 ? "&duration=" + durationSec : "");
            String body = fetch(url);
            if (body == null) {
                body = fetch("https://lrclib.net/api/search?q=" + Uri.encode(title + " " + artist));
                if (body == null) return "[]";
                JSONArray arr = new JSONArray(body);
                if (arr.length() == 0) return "[]";
                body = arr.getJSONObject(0).toString();
            }
            JSONObject o = new JSONObject(body);
            String synced = o.optString("syncedLyrics", "");
            if (synced.isEmpty()) return "[]";
            return parse(synced);
        } catch (Exception e) { return "[]"; }
    }

    private static String fetch(String url) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            c.setRequestProperty("User-Agent", "Tunely/1.0");
            if (c.getResponseCode() != 200) return null;
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            c.disconnect();
            return sb.toString();
        } catch (Exception e) { return null; }
    }

    private static String parse(String lrc) {
        JSONArray out = new JSONArray();
        for (String raw : lrc.split("\n")) {
            Matcher m = LINE.matcher(raw.trim());
            if (!m.find()) continue;
            int min = Integer.parseInt(m.group(1)), sec = Integer.parseInt(m.group(2));
            String fracS = m.group(3);
            double frac = Double.parseDouble("0." + fracS);
            double t = min * 60 + sec + frac;
            String text = m.group(4).trim();
            try { out.put(new JSONObject().put("t", t).put("text", text)); } catch (Exception ignored) { }
        }
        return out.toString();
    }
}
