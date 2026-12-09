package com.azri.tunely;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Membaca semua lagu dari penyimpanan HP lewat MediaStore (termasuk yang disimpan lewat fitur "Tambah dari link"). */
class Scanner {
    static List<Track> all(Context c) {
        List<Track> out = new ArrayList<>();
        Uri base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID};
        String sel = MediaStore.Audio.Media.IS_MUSIC + "!=0 AND " + MediaStore.Audio.Media.DURATION + ">15000";
        try (Cursor cu = c.getContentResolver().query(base, proj, sel, null, MediaStore.Audio.Media.TITLE + " ASC")) {
            if (cu != null) {
                while (cu.moveToNext()) {
                    Track t = new Track();
                    t.id = cu.getLong(0);
                    t.title = orBlank(cu.getString(1));
                    t.artist = orBlank(cu.getString(2));
                    t.album = orBlank(cu.getString(3));
                    t.duration = cu.getLong(4);
                    long albumId = cu.getLong(5);
                    t.uri = ContentUris.withAppendedId(base, t.id).toString();
                    t.art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId).toString();
                    if (t.title.isEmpty()) continue;
                    out.add(t);
                }
            }
        } catch (Exception ignored) { }
        Collections.sort(out, (a, b) -> a.title.compareToIgnoreCase(b.title));
        return out;
    }

    private static String orBlank(String s) { return s == null || s.equals("<unknown>") ? "" : s; }
}
