package com.azri.tunely;

import org.json.JSONException;
import org.json.JSONObject;

/** Satu lagu: dari HP (uri terisi) atau hasil pencarian Spotify yang belum punya berkas (uri kosong). */
class Track {
    long id;
    String title = "", artist = "", album = "", uri = "", art = "";
    long duration;

    JSONObject toJson() {
        try {
            return new JSONObject().put("id", id).put("title", title).put("artist", artist)
                    .put("album", album).put("uri", uri).put("art", art).put("duration", duration);
        } catch (JSONException e) { return new JSONObject(); }
    }

    static Track fromJson(JSONObject o) {
        Track t = new Track();
        t.id = o.optLong("id");
        t.title = o.optString("title");
        t.artist = o.optString("artist");
        t.album = o.optString("album");
        t.uri = o.optString("uri");
        t.art = o.optString("art");
        t.duration = o.optLong("duration");
        return t;
    }

    /** Dipakai untuk mencocokkan lagu Spotify dengan koleksi lokal: judul + artis, longgar (huruf kecil, tanpa simbol). */
    String matchKey() {
        return norm(title) + "|" + norm(artist);
    }

    static String norm(String s) {
        return s == null ? "" : s.toLowerCase().replaceAll("[^a-z0-9]+", " ").trim();
    }
}
