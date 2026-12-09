package com.azri.tunely;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.audiofx.Equalizer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Mesin pemutar: antrean, acak, ulang, MediaSession (kontrol di layar kunci/notifikasi), equalizer ringan. */
public class PlaybackService extends Service implements AudioManager.OnAudioFocusChangeListener {
    interface Listener { void state(boolean playing, Track t, int pos, int dur); }

    static PlaybackService instance;
    private MediaPlayer mp;
    private MediaSession session;
    private Equalizer eq;
    private AudioManager am;
    private final List<Track> queue = new ArrayList<>();
    private final List<Integer> order = new ArrayList<>();
    private int pos = -1; // indeks di "order"
    private int repeat; // 0 mati, 1 ulang satu, 2 ulang semua
    private boolean shuffle;
    private Listener listener;
    private final Handler h = new Handler(Looper.getMainLooper());
    private long lastLogged = -1;
    private boolean loggedThis;
    private Bitmap currentArt;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (mp != null) {
                try {
                    int p = mp.getCurrentPosition(), d = Math.max(1, mp.getDuration());
                    if (!loggedThis && (p > 30000 || p > d * 0.6)) { loggedThis = true; Track t = current(); if (t != null) Store.logPlay(PlaybackService.this, t); }
                    notifyState();
                } catch (Exception ignored) { }
            }
            h.postDelayed(this, 500);
        }
    };

    class Local extends Binder { PlaybackService svc() { return PlaybackService.this; } }
    private final IBinder binder = new Local();
    @Override public IBinder onBind(Intent i) { return binder; }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        session = new MediaSession(this, "Tunely");
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { prev(); }
            @Override public void onSeekTo(long p) { seek((int) p); }
            @Override public void onStop() { pause(); }
        });
        session.setActive(true);
    }

    void setListener(Listener l) { listener = l; }

    // ---------------------------------------------------------------- antrean

    void playQueue(List<Track> list, int startIndex, boolean shuf) {
        queue.clear();
        queue.addAll(list);
        shuffle = shuf;
        buildOrder(startIndex);
        pos = 0;
        playAt(order.get(0));
    }

    void addNext(Track t) {
        int idx = queue.size();
        queue.add(t);
        order.add(pos + 1, idx);
    }

    private void buildOrder(int startIndex) {
        order.clear();
        for (int i = 0; i < queue.size(); i++) order.add(i);
        if (shuffle) {
            Collections.shuffle(order);
            order.remove(Integer.valueOf(startIndex));
            order.add(0, startIndex);
        } else {
            Collections.sort(order);
            int at = order.indexOf(startIndex);
            if (at > 0) { Collections.rotate(order.subList(0, order.size()), -at); }
        }
    }

    void setShuffle(boolean s) {
        shuffle = s;
        if (queue.isEmpty() || pos < 0) return;
        int cur = order.get(pos);
        buildOrder(cur);
        pos = 0;
    }

    void setRepeat(int r) { repeat = r; }
    boolean isShuffle() { return shuffle; }
    int getRepeat() { return repeat; }

    Track current() { return (pos >= 0 && pos < order.size()) ? queue.get(order.get(pos)) : null; }
    List<Track> queueList() { return queue; }

    private void playAt(int qIdx) {
        Track t = queue.get(qIdx);
        try {
            if (mp != null) { mp.reset(); } else {
                mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                mp.setOnCompletionListener(m -> onFinished());
            }
            mp.setDataSource(this, Uri.parse(t.uri));
            mp.setOnPreparedListener(m -> {
                requestFocus();
                m.start();
                setupEq();
                loggedThis = false;
                lastLogged = t.id;
                loadArt(t);
                startForeground(21, buildNotif(t, true));
                notifyState();
            });
            mp.prepareAsync();
        } catch (Exception e) {
            h.postDelayed(this::next, 300);
            return;
        }
        h.removeCallbacks(ticker);
        h.post(ticker);
    }

    private void loadArt(Track t) {
        currentArt = null;
        if (t.art == null || t.art.isEmpty()) return;
        new Thread(() -> {
            try {
                Bitmap b = android.provider.MediaStore.Images.Media.getBitmap(getContentResolver(), Uri.parse(t.art));
                currentArt = b;
                h.post(() -> { if (mp != null && mp.isPlaying()) startForeground(21, buildNotif(t, true)); });
            } catch (Exception ignored) { }
        }).start();
    }

    private void setupEq() {
        try {
            if (eq == null) { eq = new Equalizer(0, mp.getAudioSessionId()); eq.setEnabled(true); }
            else eq.setEnabled(true);
        } catch (Exception ignored) { eq = null; }
    }

    short[] eqBandRange() { try { return eq == null ? new short[]{-1500, 1500} : eq.getBandLevelRange(); } catch (Exception e) { return new short[]{-1500, 1500}; } }
    int eqBands() { try { return eq == null ? 5 : eq.getNumberOfBands(); } catch (Exception e) { return 5; } }
    void eqSet(int band, int level) { try { if (eq != null) eq.setBandLevel((short) band, (short) level); } catch (Exception ignored) { } }

    private void onFinished() {
        if (repeat == 1) { playAt(order.get(pos)); return; }
        next();
    }

    void next() {
        if (order.isEmpty()) return;
        pos++;
        if (pos >= order.size()) {
            if (repeat == 2) pos = 0; else { pos = order.size() - 1; pause(); return; }
        }
        playAt(order.get(pos));
    }

    void prev() {
        if (order.isEmpty()) return;
        if (mp != null && mp.getCurrentPosition() > 3000) { seek(0); return; }
        pos--;
        if (pos < 0) pos = repeat == 2 ? order.size() - 1 : 0;
        playAt(order.get(pos));
    }

    void resume() {
        if (mp == null) return;
        requestFocus();
        mp.start();
        Track t = current();
        if (t != null) startForeground(21, buildNotif(t, true));
        notifyState();
    }

    void pause() {
        if (mp == null) return;
        try { mp.pause(); } catch (Exception ignored) { }
        Track t = current();
        if (t != null) startForeground(21, buildNotif(t, false));
        notifyState();
    }

    void playPause() { if (mp != null && mp.isPlaying()) pause(); else resume(); }

    void seek(int ms) { try { if (mp != null) mp.seekTo(ms); } catch (Exception ignored) { } }

    void playFromQueueIndex(int qIdx) {
        int at = order.indexOf(qIdx);
        if (at < 0) { order.add(0, qIdx); at = 0; }
        pos = at;
        playAt(qIdx);
    }

    boolean isPlaying() { try { return mp != null && mp.isPlaying(); } catch (Exception e) { return false; } }
    int position() { try { return mp != null ? mp.getCurrentPosition() : 0; } catch (Exception e) { return 0; } }
    int duration() { try { return mp != null ? mp.getDuration() : 0; } catch (Exception e) { return 0; } }

    private void requestFocus() {
        try {
            AudioAttributes attrs = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
            android.media.AudioFocusRequest r = new android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs).setOnAudioFocusChangeListener(this).build();
            am.requestAudioFocus(r);
        } catch (Exception ignored) { }
    }

    @Override public void onAudioFocusChange(int f) {
        if (f == AudioManager.AUDIOFOCUS_LOSS || f == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause();
    }

    private void notifyState() {
        if (listener != null) listener.state(isPlaying(), current(), position(), duration());
        try {
            PlaybackState.Builder b = new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                            | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
                    .setState(isPlaying() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, position(), 1f);
            session.setPlaybackState(b.build());
        } catch (Exception ignored) { }
    }

    private Notification buildNotif(Track t, boolean playing) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("play", "Pemutaran", NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Notification.MediaStyle style = new Notification.MediaStyle().setMediaSession(session.getSessionToken());
        Notification.Builder b = new Notification.Builder(this, "play")
                .setSmallIcon(R.drawable.ic_tunely).setContentTitle(t.title).setContentText(t.artist)
                .setContentIntent(pi).setOngoing(playing).setStyle(style);
        if (currentArt != null) b.setLargeIcon(currentArt);
        b.addAction(new Notification.Action(0, "Sebelumnya", act("prev")));
        b.addAction(new Notification.Action(0, playing ? "Jeda" : "Putar", act(playing ? "pause" : "play")));
        b.addAction(new Notification.Action(0, "Berikutnya", act("next")));
        return b.build();
    }

    private PendingIntent act(String a) {
        Intent i = new Intent(this, PlaybackService.class).setAction(a);
        return Build.VERSION.SDK_INT >= 26 ? PendingIntent.getForegroundService(this, a.hashCode(), i, PendingIntent.FLAG_IMMUTABLE)
                : PendingIntent.getService(this, a.hashCode(), i, PendingIntent.FLAG_IMMUTABLE);
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && i.getAction() != null) {
            switch (i.getAction()) {
                case "play": resume(); break;
                case "pause": pause(); break;
                case "next": next(); break;
                case "prev": prev(); break;
                default: break;
            }
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        h.removeCallbacks(ticker);
        try { if (mp != null) mp.release(); } catch (Exception ignored) { }
        try { if (eq != null) eq.release(); } catch (Exception ignored) { }
        try { session.release(); } catch (Exception ignored) { }
        instance = null;
        super.onDestroy();
    }
}
