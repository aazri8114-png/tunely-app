package com.azri.tunely;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Semua data yang disimpan di HP: playlist, favorit, riwayat putar (buat Wrapped), dan setelan. */
class Store {
    private static SharedPreferences sp(Context c) { return c.getApplicationContext().getSharedPreferences("tunely", Context.MODE_PRIVATE); }

    static int num(Context c, String k, int d) { return sp(c).getInt(k, d); }
    static void setNum(Context c, String k, int v) { sp(c).edit().putInt(k, v).apply(); }
    static boolean bool(Context c, String k, boolean d) { return sp(c).getBoolean(k, d); }
    static void setBool(Context c, String k, boolean v) { sp(c).edit().putBoolean(k, v).apply(); }
    static String str(Context c, String k, String d) { return sp(c).getString(k, d); }
    static void setStr(Context c, String k, String v) { sp(c).edit().putString(k, v).apply(); }

    // ---------------------------------------------------------------- playlist

    static JSONObject playlists(Context c) {
        try { return new JSONObject(str(c, "playlists", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    static void savePlaylists(Context c, JSONObject p) { setStr(c, "playlists", p.toString()); }

    static void createPlaylist(Context c, String name) {
        JSONObject p = playlists(c);
        try { if (!p.has(name)) p.put(name, new JSONArray()); } catch (Exception ignored) { }
        savePlaylists(c, p);
    }

    static void deletePlaylist(Context c, String name) {
        JSONObject p = playlists(c);
        p.remove(name);
        savePlaylists(c, p);
    }

    static void addToPlaylist(Context c, String name, long trackId) {
        JSONObject p = playlists(c);
        try {
            JSONArray a = p.has(name) ? p.getJSONArray(name) : new JSONArray();
            for (int i = 0; i < a.length(); i++) if (a.optLong(i) == trackId) { return; }
            a.put(trackId);
            p.put(name, a);
        } catch (Exception ignored) { }
        savePlaylists(c, p);
    }

    static void removeFromPlaylist(Context c, String name, long trackId) {
        JSONObject p = playlists(c);
        try {
            JSONArray a = p.optJSONArray(name);
            if (a == null) return;
            JSONArray out = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (a.optLong(i) != trackId) out.put(a.optLong(i));
            p.put(name, out);
        } catch (Exception ignored) { }
        savePlaylists(c, p);
    }

    // ---------------------------------------------------------------- favorit

    static JSONArray favorites(Context c) {
        try { return new JSONArray(str(c, "fav", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static boolean isFavorite(Context c, long id) {
        JSONArray a = favorites(c);
        for (int i = 0; i < a.length(); i++) if (a.optLong(i) == id) return true;
        return false;
    }

    static void toggleFavorite(Context c, long id) {
        JSONArray a = favorites(c);
        JSONArray out = new JSONArray();
        boolean found = false;
        for (int i = 0; i < a.length(); i++) {
            long v = a.optLong(i);
            if (v == id) { found = true; continue; }
            out.put(v);
        }
        if (!found) out.put(id);
        setStr(c, "fav", out.toString());
    }

    // ---------------------------------------------------------------- riwayat putar (untuk Wrapped)

    /** Dipanggil sekali per lagu setiap kali diputar sampai cukup lama (lihat PlaybackService). */
    static void logPlay(Context c, Track t) {
        try {
            JSONArray h = new JSONArray(str(c, "history", "[]"));
            h.put(new JSONObject().put("t", t.title).put("a", t.artist).put("ts", System.currentTimeMillis()));
            // batasi ukuran biar tidak membengkak tanpa batas
            if (h.length() > 20000) {
                JSONArray trimmed = new JSONArray();
                for (int i = h.length() - 15000; i < h.length(); i++) trimmed.put(h.get(i));
                h = trimmed;
            }
            setStr(c, "history", h.toString());
        } catch (Exception ignored) { }
    }

    static JSONArray history(Context c) {
        try { return new JSONArray(str(c, "history", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    /** Ringkasan Wrapped dari riwayat lokal: tahun berjalan saja. */
    static JSONObject wrapped(Context c) {
        JSONArray h = history(c);
        Calendar cal = Calendar.getInstance();
        int year = cal.get(Calendar.YEAR);
        java.util.Map<String, Integer> songCount = new java.util.HashMap<>();
        java.util.Map<String, Integer> artistCount = new java.util.HashMap<>();
        int totalPlays = 0;
        for (int i = 0; i < h.length(); i++) {
            JSONObject o = h.optJSONObject(i);
            if (o == null) continue;
            cal.setTimeInMillis(o.optLong("ts"));
            if (cal.get(Calendar.YEAR) != year) continue;
            String song = o.optString("t") + " — " + o.optString("a");
            String artist = o.optString("a");
            if (artist.isEmpty()) continue;
            songCount.put(song, (songCount.getOrDefault(song, 0)) + 1);
            artistCount.put(artist, (artistCount.getOrDefault(artist, 0)) + 1);
            totalPlays++;
        }
        JSONObject out = new JSONObject();
        try {
            out.put("year", year).put("totalPlays", totalPlays);
            out.put("topSongs", top(songCount, 5));
            out.put("topArtists", top(artistCount, 5));
            int minutes = (int) (totalPlays * 3.3); // perkiraan kasar, karena durasi asli tidak selalu tercatat
            out.put("minutes", minutes);
        } catch (Exception ignored) { }
        return out;
    }

    private static JSONArray top(java.util.Map<String, Integer> m, int n) {
        List<java.util.Map.Entry<String, Integer>> l = new ArrayList<>(m.entrySet());
        l.sort((a, b) -> b.getValue() - a.getValue());
        JSONArray out = new JSONArray();
        for (int i = 0; i < Math.min(n, l.size()); i++) {
            try { out.put(new JSONObject().put("name", l.get(i).getKey()).put("count", l.get(i).getValue())); } catch (Exception ignored) { }
        }
        return out;
    }
}
