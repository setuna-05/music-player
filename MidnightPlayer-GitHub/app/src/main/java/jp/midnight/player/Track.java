package jp.midnight.player;

import android.net.Uri;

public class Track {
    public final long id, albumId, duration;
    public final String title, artist, album, filename;
    public final Uri uri;
    public Track(long id, long albumId, long duration, String title, String artist, String album, String filename, Uri uri) {
        this.id=id; this.albumId=albumId; this.duration=duration;
        this.filename=filename; this.title=title; this.artist=artist; this.album=album; this.uri=uri;
    }
}
