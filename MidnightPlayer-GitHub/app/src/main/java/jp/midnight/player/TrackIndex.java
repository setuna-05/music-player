package jp.midnight.player;

import java.util.List;
import java.util.Locale;

final class TrackIndex {
    private TrackIndex() {}
    static int indexOf(List<Track> tracks,long id) {
        for(int i=0;i<tracks.size();i++) if(tracks.get(i).id==id) return i;
        return -1;
    }
    static String albumKey(long id,String title) {
        return id+"|"+title;
    }
    static boolean matches(Track track,String query) {
        String q=query.toLowerCase(Locale.ROOT);
        return track.title.toLowerCase(Locale.ROOT).contains(q) ||
            track.filename.toLowerCase(Locale.ROOT).contains(q);
    }
}
