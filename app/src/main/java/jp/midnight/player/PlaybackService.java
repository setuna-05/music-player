package jp.midnight.player;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.session.*;
import android.os.*;
import java.util.*;

public class PlaybackService extends Service {
    public class LocalBinder extends Binder { PlaybackService service() { return PlaybackService.this; } }
    private final LocalBinder binder = new LocalBinder();
    private MediaPlayer player;
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private final ArrayList<Track> queue = new ArrayList<>();
    private final ArrayList<Track> order = new ArrayList<>();
    private int index = -1;
    public int mode = 0;
    public Runnable listener;
    private boolean ready, wantPlay, completed;
    private final BroadcastReceiver noisyReceiver=new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            if(AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                wantPlay=false;
                if(playing()) pause();
            }
        }
    };
    private float volume=1f;
    public void setVolume(float value) {
        volume=Math.max(0f,Math.min(1f,value));
        if(player!=null && ready) player.setVolume(volume,volume);
        getSharedPreferences("audio",0).edit().putFloat("volume",volume).apply();
    }
    public Track current() { return index >= 0 && index < order.size() ? order.get(index) : null; }
    public ArrayList<Track> queueSnapshot() { return new ArrayList<>(order); }
    public void enqueue(Track t) {
        for(Track item:order) if(item.id==t.id) return;
        queue.add(t); order.add(t); update();
    }
    public void removeFromQueue(Set<Long> ids) {
        Track current=current();
        int oldIndex=index;
        order.removeIf(t->ids.contains(t.id));
        queue.removeIf(t->ids.contains(t.id));
        if(current==null) {
            index=-1;
            if(order.isEmpty()) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); }
            if(listener!=null) listener.run();
            return;
        }
        if(current!=null && !ids.contains(current.id)) {
            index=order.indexOf(current); update(); return;
        }
        if(order.isEmpty()) {
            releasePlayer(); index=-1; wantPlay=false;
            audio.abandonAudioFocusRequest(focus);
            session.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_STOPPED,0,0).build());
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
            if(listener!=null) listener.run();
        } else {
            index=Math.min(Math.max(0,oldIndex),order.size()-1); load();
        }
    }
    public void playQueueIndex(int n) {
        if(n>=0 && n<order.size()) { index=n; load(); }
    }
    public void playQueueId(long id) {
        int i=TrackIndex.indexOf(order,id);
        if(i>=0) playQueueIndex(i);
    }
    public boolean playing() { return ready && player != null && player.isPlaying(); }
    public int position() { return ready ? player.getCurrentPosition() : 0; }
    public int duration() { return ready ? player.getDuration() : 0; }
    public void seek(int ms) { if (ready) player.seekTo(ms); }
    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            if (playing()) pause();
        }
    };
    @Override public void onCreate() {
        super.onCreate();
        registerReceiver(noisyReceiver,new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        volume=getSharedPreferences("audio",0).getFloat("volume",1f);
        audio=(AudioManager)getSystemService(AUDIO_SERVICE);
        AudioAttributes attrs=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs).setOnAudioFocusChangeListener(focusListener).build();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("playback","音楽再生",NotificationManager.IMPORTANCE_LOW));
        session=new MediaSession(this,"Midnight");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { previous(); }
            @Override public void onSeekTo(long pos) { seek((int)pos); }
        });
        session.setActive(true);
    }
    @Override public IBinder onBind(Intent i) { return binder; }
    @Override public int onStartCommand(Intent i,int flags,int id) {
        if (i != null && i.getAction()!=null) switch(i.getAction()) {
            case "toggle": if (playing()) pause(); else resume(); break;
            case "next": next(); break;
            case "prev": previous(); break;
        }
        return START_NOT_STICKY;
    }
    public void setQueue(List<Track> tracks, int start) {
        queue.clear(); queue.addAll(tracks); order.clear(); order.addAll(tracks);
        if (mode==2 && start>=0 && start<order.size()) {
            Track first=order.remove(start); Collections.shuffle(order); order.add(0,first); start=0;
        }
        index=start; load();
    }
    public void cycleMode() {
        Track t=current(); mode=(mode+1)%4;
        order.clear(); order.addAll(queue);
        if (mode==2) Collections.shuffle(order);
        index=t==null?-1:order.indexOf(t); update();
    }
    private void load() {
        releasePlayer(); completed=false; Track t=current(); if(t==null) { update(); return; }
        wantPlay=true;
        startService(new Intent(this,PlaybackService.class));
        showNotification();
        try {
            MediaPlayer p=new MediaPlayer(); player=p;
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            p.setDataSource(this,t.uri);
            p.setOnPreparedListener(mp -> {
                if (mp!=player) return;
                ready=true;
                mp.setVolume(volume,volume);
                if(wantPlay && audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED) mp.start();
                update();
            });
            p.setOnCompletionListener(mp -> {
                if(mp!=player) return;
                if(mode==1) { mp.seekTo(0); mp.start(); update(); }
                else if(index+1<order.size()) { index++; load(); }
                else if(mode==3 && !queue.isEmpty()) { index=0; load(); }
                else if(mode==2 && !queue.isEmpty()) { Collections.shuffle(order); index=0; load(); }
                else {
                    wantPlay=false; completed=true; releasePlayer();
                    audio.abandonAudioFocusRequest(focus); update();
                }
            });
            p.setOnErrorListener((mp,w,e) -> { if(mp==player) { releasePlayer(); stopForeground(STOP_FOREGROUND_REMOVE); update(); } return true; });
            p.prepareAsync();
        } catch(Exception e) { releasePlayer(); stopForeground(STOP_FOREGROUND_REMOVE); update(); }
        update();
    }
    public void resume() {
        if(current()==null) return;
        if(completed) { index=0; load(); return; }
        if(player==null) { load(); return; }
        wantPlay=true;
        if(ready && audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            startService(new Intent(this,PlaybackService.class)); player.start(); update();
        }
    }
    public void pause() {
        wantPlay=false; if(playing()) player.pause();
        audio.abandonAudioFocusRequest(focus); update();
    }
    public void next() {
        if(order.isEmpty()) return;
        if(index+1<order.size()) index++;
        else if(mode==2) { Collections.shuffle(order); index=0; }
        else index=0;
        load();
    }
    public void previous() {
        if(order.isEmpty()) return;
        if(ready && position()>3000) { seek(0); return; }
        index=(index-1+order.size())%order.size(); load();
    }
    private void update() {
        Track t=current();
        if(t!=null) {
            session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,t.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST,t.artist).putLong(MediaMetadata.METADATA_KEY_DURATION,t.duration).build());
            session.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_SEEK_TO)
                .setState(playing()?PlaybackState.STATE_PLAYING:PlaybackState.STATE_PAUSED,position(),1f).build());
            showNotification();
        }
        if(listener!=null) listener.run();
    }
    private PendingIntent action(String a,int n) {
        return PendingIntent.getService(this,n,new Intent(this,PlaybackService.class).setAction(a),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    private void showNotification() {
        Track t=current(); if(t==null) return;
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification n=new Notification.Builder(this,"playback").setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(t.title).setContentText(t.artist).setContentIntent(open).setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous,"前へ",action("prev",1)).build())
            .addAction(new Notification.Action.Builder(playing()?android.R.drawable.ic_media_pause:android.R.drawable.ic_media_play,"再生 / 一時停止",action("toggle",2)).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next,"次へ",action("next",3)).build())
            .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0,1,2)).build();
        startForeground(1,n);
    }
    private void releasePlayer() { ready=false; if(player!=null) { player.release(); player=null; } }
    @Override public void onDestroy() {
        unregisterReceiver(noisyReceiver);
        releasePlayer(); audio.abandonAudioFocusRequest(focus); session.release(); super.onDestroy();
    }
}
