package jp.midnight.player;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class TrackIndexTest {
    private Track track(long id,String title,String file) {
        return new Track(id,1,1000,title,"Artist","Album",file,null);
    }
    @Test public void filteredQueueUsesIds() {
        Track a=track(10,"One","one.mp3"), b=track(20,"Two","two.mp3"), c=track(30,"Three","three.mp3");
        assertEquals(1,TrackIndex.indexOf(Arrays.asList(a,c),30));
        assertEquals(2,TrackIndex.indexOf(Arrays.asList(a,b,c),30));
        assertEquals(-1,TrackIndex.indexOf(Arrays.asList(a,c),20));
    }
    @Test public void searchMatchesTitleAndFilename() {
        Track t=track(1,"Night Music","mix_01.mp3");
        assertTrue(TrackIndex.matches(t,"NIGHT"));
        assertTrue(TrackIndex.matches(t,"01.mp3"));
        assertFalse(TrackIndex.matches(t,"day"));
    }
    @Test public void sameNameAlbumsRemainSeparate() {
        assertNotEquals(TrackIndex.albumKey(10,"Live"),TrackIndex.albumKey(20,"Live"));
    }
}
