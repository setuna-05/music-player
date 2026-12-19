package jp.midnight.player;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.*;
import android.provider.MediaStore;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

public class MainActivity extends ComponentActivity {
    final int bg=0xff101218, panel=0xff1b1e28, accent=0xffac91ff, fg=0xfff1eff8, muted=0xffa8aabc;
    final ArrayList<Track> tracks=new ArrayList<>();
    final HashMap<Long,Track> tracksById=new HashMap<>();
    final java.util.concurrent.ExecutorService libraryWorker=java.util.concurrent.Executors.newSingleThreadExecutor();
    int scanGeneration=0;
    LinkedHashMap<String,ArrayList<Track>> albumCache, artistCache;
    final LinkedHashMap<String,ArrayList<Long>> playlists=new LinkedHashMap<>();
    LinearLayout root, nav, body, playerBar;
    LinearLayout headerActions;
    boolean selecting=false;
    boolean choosingPlaylist=false;
    String addingToPlaylist=null;
    View activeUnderline;
    FrameLayout navHost;
    final String[] tabKeys={"all","lists","albums","artists"};
    final LinkedHashSet<Long> selected=new LinkedHashSet<>();
    ArrayList<Track> selectionSource;
    EditText search;
    LinearLayout rows;
    ScrollView listScroll;
    ListView virtualList;
    TrackAdapter trackAdapter;
    PlaybackService service;
    String page="all", detail=null, query="";
    boolean bound=false;
    Bundle restoredState;
    AdController ads;
    FrameLayout adSlot;
    float swipeX,swipeY;
    boolean swipeEligible=false, draggingPlaylist=false;
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN) {
            swipeX=e.getRawX(); swipeY=e.getRawY();
            swipeEligible=false;
            if(body!=null && nav!=null && !selecting && !choosingPlaylist && detail==null && !page.equals("queue")) {
                int[] pos=new int[2]; nav.getLocationOnScreen(pos);
                int[] bottom=new int[2]; playerBar.getLocationOnScreen(bottom);
                swipeEligible=swipeY>=pos[1] && swipeY<bottom[1];
            }
        } else if(action==MotionEvent.ACTION_MOVE && swipeEligible && !draggingPlaylist) {
            float dx=e.getRawX()-swipeX, dy=e.getRawY()-swipeY;
            if(activeUnderline!=null && Math.abs(dx)>Math.abs(dy)*1.7f && nav!=null) {
                float width=nav.getWidth()/4f;
                int index=Arrays.asList(tabKeys).indexOf(page);
                if(index>=0) {
                    activeUnderline.animate().cancel();
                    float x=index*width+Math.max(-width,Math.min(width,dx));
                    activeUnderline.setX(Math.max(0,Math.min(3*width,x))+dp(12));
                }
            }
        } else if(action==MotionEvent.ACTION_UP && swipeEligible && !draggingPlaylist) {
            float dx=e.getRawX()-swipeX, dy=e.getRawY()-swipeY;
            swipeEligible=false;
            if(Math.abs(dx)>dp(70) && Math.abs(dx)>Math.abs(dy)*1.7f) {
                MotionEvent cancel=MotionEvent.obtain(e); cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel); cancel.recycle();
                String[] pages={"all","lists","albums","artists"};
                int n=Arrays.asList(pages).indexOf(page);
                if(n>=0) {
                    page=pages[(n+(dx>0?1:3))%4]; detail=null; query=""; render();
                }
                return true;
            }
            moveUnderline(true);
        } else if(action==MotionEvent.ACTION_CANCEL) {
            swipeEligible=false;
            moveUnderline(true);
        }
        return super.dispatchTouchEvent(e);
    }
    final Handler handler=new Handler(Looper.getMainLooper());
    final ServiceConnection connection=new ServiceConnection() {
        public void onServiceConnected(ComponentName n, IBinder b) {
            service=((PlaybackService.LocalBinder)b).service(); bound=true;
            service.listener=()-> { renderPlayer(); if(page.equals("queue") && !selecting) render(); }; renderPlayer();
            if(page.equals("queue")) {
                if(selecting) selectionSource=service.queueSnapshot();
                render();
            }
        }
        public void onServiceDisconnected(ComponentName n) { bound=false; service=null; }
    };
    final Runnable tick=new Runnable() { public void run() { if(service!=null) renderProgress(); handler.postDelayed(this,1000); } };
    int dp(int x) { return Math.round(x*getResources().getDisplayMetrics().density); }
    void moveUnderline(boolean animate) {
        if(activeUnderline==null || nav==null) return;
        int index=Arrays.asList(tabKeys).indexOf(page);
        activeUnderline.setVisibility(index<0?View.INVISIBLE:View.VISIBLE);
        if(index<0 || nav.getWidth()==0) return;
        float target=index*nav.getWidth()/4f+dp(12);
        activeUnderline.animate().cancel();
        if(animate) activeUnderline.animate().x(target).setDuration(180).start();
        else activeUnderline.setX(target);
    }
    TextView label(String s,int size,int color) {
        TextView t=new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); return t;
    }
    LinearLayout column() { LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    void pad(View v,int p) { v.setPadding(dp(p),dp(p),dp(p),dp(p)); }
    void volumeDialog(Runnable closed) {
        LinearLayout box=column(); pad(box,20);
        int initial=Math.round(getSharedPreferences("audio",0).getFloat("volume",1f)*100);
        TextView value=label(initial+"%",18,fg); value.setGravity(Gravity.CENTER); box.addView(value);
        SeekBar slider=new SeekBar(this); slider.setMax(100); slider.setProgress(initial);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(accent)); box.addView(slider);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar,int progress,boolean user) {
                value.setText(progress+"%");
                if(user) {
                    if(service!=null) service.setVolume(progress/100f);
                    else getSharedPreferences("audio",0).edit().putFloat("volume",progress/100f).apply();
                }
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("アプリ音量").setView(box).setPositiveButton("閉じる",null).create();
        dialog.setOnDismissListener(d->closed.run()); dialog.show();
    }
    void weight(LinearLayout l,View v) { l.addView(v,new LinearLayout.LayoutParams(0,-2,1)); }
    Button button(String s,Runnable r) {
        Button b=new Button(this); b.setText(s); b.setTextColor(fg); b.setTextSize(12); b.setAllCaps(false);
        b.setBackgroundColor(Color.TRANSPARENT); b.setStateListAnimator(null);
        b.setOnTouchListener((v,e)->{
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN) b.setTextColor(accent);
            if(e.getActionMasked()==MotionEvent.ACTION_UP || e.getActionMasked()==MotionEvent.ACTION_CANCEL) b.setTextColor(fg);
            return false;
        });
        b.setMinWidth(0); b.setMinimumWidth(0); b.setPadding(dp(3),0,dp(3),0);
        b.setOnClickListener(v->r.run()); return b;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(Build.VERSION.SDK_INT>=30) getWindow().setDecorFitsSystemWindows(false);
        else getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        getWindow().setStatusBarColor(Color.TRANSPARENT); getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if(!navigateBack()) {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        });
        readPlaylists();
        restoredState=state;
        if(state!=null) {
            page=state.getString("page","all"); detail=state.getString("detail");
            query=state.getString("query",""); selecting=state.getBoolean("selecting");
            choosingPlaylist=state.getBoolean("choosing"); addingToPlaylist=state.getString("adding");
            long[] ids=state.getLongArray("selected");
            if(ids!=null) for(long id:ids) selected.add(id);
        }
        root=column(); root.setBackgroundColor(bg); setContentView(root);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30) {
                android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(i.left,i.top,i.right,i.bottom);
            } else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18),dp(8),dp(12),dp(8)); root.addView(header);
        TextView title=label("music player",21,fg); title.setTypeface(Typeface.DEFAULT,Typeface.BOLD); weight(header,title);
        headerActions=new LinearLayout(this); header.addView(headerActions);
        renderHeader();
        navHost=new FrameLayout(this); navHost.setBackgroundColor(panel);
        root.addView(navHost,-1,dp(44));
        nav=new LinearLayout(this); navHost.addView(nav,-1,-1);
        activeUnderline=new View(this); activeUnderline.setBackgroundColor(accent);
        navHost.addView(activeUnderline,new FrameLayout.LayoutParams(dp(1),dp(2),Gravity.BOTTOM|Gravity.LEFT));
        navHost.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol) {
                FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)activeUnderline.getLayoutParams();
                lp.width=Math.max(1,(r-l)/4-dp(24)); activeUnderline.setLayoutParams(lp);
                moveUnderline(false);
            }
        });
        body=column(); root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        adSlot=new FrameLayout(this);
        LinearLayout.LayoutParams adParams=new LinearLayout.LayoutParams(-1,-2);
        adParams.setMargins(0,dp(8),0,dp(12)); root.addView(adSlot,adParams);
        adSlot.setVisibility(View.GONE);
        playerBar=column(); playerBar.setBackgroundColor(panel); root.addView(playerBar);
        ads=new AdController(this,adSlot,()->renderHeader()); ads.start();
        bindService(new Intent(this,PlaybackService.class),connection,BIND_AUTO_CREATE);
        render(); renderPlayer(); handler.post(tick);
        if(hasPermission()) scan();
        else requestPermissions(new String[]{permission()},10);
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("page",page); out.putString("detail",detail); out.putString("query",query);
        out.putBoolean("selecting",selecting); out.putBoolean("choosing",choosingPlaylist);
        out.putString("adding",addingToPlaylist);
        long[] ids=new long[selected.size()]; int i=0; for(Long id:selected) ids[i++]=id;
        out.putLongArray("selected",ids);
        out.putInt("first",virtualList==null?0:virtualList.getFirstVisiblePosition());
        out.putInt("offset",virtualList==null || virtualList.getChildCount()==0?0:virtualList.getChildAt(0).getTop());
        if(pendingDelete!=null) out.putLong("deleteId",pendingDelete.id);
    }
    void restoreLibraryState() {
        if(restoredState==null) return;
        Bundle s=restoredState; restoredState=null;
        if(selecting) {
            if(page.equals("queue") && service!=null) selectionSource=service.queueSnapshot();
            else if(detail!=null && addingToPlaylist==null) {
                selectionSource=groups().get(detail);
            } else selectionSource=new ArrayList<>(tracks);
        }
        if(s.containsKey("deleteId")) for(Track t:tracks) if(t.id==s.getLong("deleteId")) pendingDelete=t;
        render();
        ListView list=virtualList;
        if(list!=null) list.post(()->list.setSelectionFromTop(s.getInt("first"),s.getInt("offset")));
    }
    void renderHeader() {
        if(headerActions==null) return;
        headerActions.removeAllViews();
        if(ads!=null && ads.privacyOptionsRequired())
            headerActions.addView(headerAction("広告設定",()->ads.privacyOptions()));
        if(choosingPlaylist) {
            headerActions.addView(headerAction("戻る",()->{choosingPlaylist=false;render();}));
            return;
        }
        if(addingToPlaylist!=null) {
            headerActions.addView(headerAction("取消",()->endSelection()));
            headerActions.addView(headerAction("追加",()->finishPlaylistSelection()));
            return;
        }
        if(selecting) {
            headerActions.addView(headerAction("取消",()->endSelection()));
            headerActions.addView(headerAction("キュー削除",()->removeSelected()));
            headerActions.addView(headerAction("プレイリスト",()->addSelectedToList()));
            return;
        }
        LinearLayout volumeTab=column();
        TextView volumeName=label("音量",12,fg); volumeName.setGravity(Gravity.CENTER);
        volumeTab.addView(volumeName,dp(60),dp(42));
        View volumeLine=new View(this); volumeLine.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout.LayoutParams volumeBar=new LinearLayout.LayoutParams(-1,dp(2));
        volumeBar.setMargins(dp(12),0,dp(12),0); volumeTab.addView(volumeLine,volumeBar);
        volumeTab.setOnClickListener(v->{
            volumeName.setTextColor(accent); volumeLine.setBackgroundColor(accent);
            volumeDialog(()->{volumeName.setTextColor(fg); volumeLine.setBackgroundColor(Color.TRANSPARENT);});
        });
        headerActions.addView(volumeTab);
    }
    View headerAction(String text,Runnable action) {
        TextView v=label(text,12,fg); v.setGravity(Gravity.CENTER); v.setPadding(dp(8),0,dp(8),0);
        v.setMinHeight(dp(42)); v.setOnClickListener(w->action.run()); return v;
    }
    String permission() { return Build.VERSION.SDK_INT>=33?Manifest.permission.READ_MEDIA_AUDIO:Manifest.permission.READ_EXTERNAL_STORAGE; }
    boolean hasPermission() { return checkSelfPermission(permission())==PackageManager.PERMISSION_GRANTED; }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] g) {
        if(code==32) {
            super.onRequestPermissionsResult(code,p,g);
            if(g.length>0 && g[0]==PackageManager.PERMISSION_GRANTED && pendingDelete!=null) legacyDelete(pendingDelete);
            return;
        }
        super.onRequestPermissionsResult(code,p,g); if(hasPermission()) scan(); else render();
    }
    void scan() {
        if(!hasPermission()) { requestPermissions(new String[]{permission()},10); return; }
        final int generation=++scanGeneration;
        libraryWorker.execute(()->scanLibrary(generation));
    }
    void scanLibrary(int generation) {
        ArrayList<Track> found=new ArrayList<>();
        HashMap<Long,Long> addedDates=new HashMap<>();
        String[] cols={MediaStore.Audio.Media._ID,MediaStore.Audio.Media.TITLE,MediaStore.Audio.Media.ARTIST,MediaStore.Audio.Media.ALBUM,MediaStore.Audio.Media.ALBUM_ID,MediaStore.Audio.Media.DURATION,MediaStore.Audio.Media.DISPLAY_NAME,MediaStore.Audio.Media.DATE_ADDED};
        try(Cursor c=getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,cols,null,null,MediaStore.Audio.Media.TITLE+" COLLATE NOCASE ASC")) {
            if(c!=null) while(c.moveToNext()) {
                long id=c.getLong(0);
                if(c.getLong(5)<=0) continue;
                addedDates.put(id,c.getLong(7));
                found.add(new Track(id,c.getLong(4),c.getLong(5),clean(c.getString(1),"無題"),clean(c.getString(2),"Unknown"),clean(c.getString(3),"Unknown"),clean(c.getString(6),""),ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,id)));
            }
            found.sort((a,b)->{
                int date=Long.compare(addedDates.getOrDefault(b.id,0L),addedDates.getOrDefault(a.id,0L));
                return date!=0?date:Long.compare(b.id,a.id);
            });
        } catch(Exception e) {
            runOnUiThread(()->{ if(!isDestroyed() && generation==scanGeneration)
                Toast.makeText(this,"音声一覧を取得できませんでした",Toast.LENGTH_LONG).show(); });
            return;
        }
        runOnUiThread(()->{
            if(isDestroyed() || generation!=scanGeneration) return;
            tracks.clear(); tracks.addAll(found);
            tracksById.clear(); for(Track t:tracks) tracksById.put(t.id,t);
            albumCache=null; artistCache=null;
            if(restoredState!=null) restoreLibraryState(); else render();
        });
    }
    String clean(String s,String fallback) { return s==null||s.trim().isEmpty()||s.equals("<unknown>")?fallback:s; }
    void render() {
        renderHeader();
        if(choosingPlaylist) {
            navHost.setVisibility(View.GONE); body.removeAllViews(); renderPlaylistPicker(); return;
        }
        navHost.setVisibility(View.VISIBLE);
        if(nav.getChildCount()==0) {
            String[] names={"一覧","プレイリスト","アルバム","アーティスト"};
            for(int i=0;i<tabKeys.length;i++) {
                final String k=tabKeys[i];
                TextView name=label(names[i],12,fg);
                name.setGravity(Gravity.CENTER); name.setSingleLine();
                name.setOnClickListener(v->{selecting=false;selected.clear();page=k;detail=null;query="";render();});
                nav.addView(name,new LinearLayout.LayoutParams(0,-1,1));
            }
        }
        for(int i=0;i<tabKeys.length;i++)
            ((TextView)nav.getChildAt(i)).setTextColor(page.equals(tabKeys[i])?accent:fg);
        moveUnderline(true);
        body.removeAllViews(); rows=null; search=null; virtualList=null; trackAdapter=null;
        if(page.equals("queue")) {
            LinearLayout line=new LinearLayout(this); body.addView(line);
            weight(line,button("← 戻る",()->{selecting=false;selected.clear();page="all";query="";render();}));
            TextView queueTitle=label("キュー",18,accent); queueTitle.setGravity(Gravity.CENTER);
            weight(line,queueTitle);
            searchLine(false);
            makeVirtualList(); showTracks(scopeFiltered()); return;
        }
        if(detail!=null) {
            LinearLayout line=new LinearLayout(this); body.addView(line);
            weight(line,button("← 戻る",()->{if(selecting) endSelection(); else {detail=null;render();}}));
            TextView name=label(groupTitle(detail),18,accent); pad(name,12); weight(line,name);
            if(selecting) { searchLine(false); makeVirtualList(); showTracks(scopeFiltered()); }
            else { showDetail(); }
            return;
        }
        if(page.equals("all")) {
            searchLine(true);
            makeVirtualList(); showTracks(scopeFiltered());
            if(!hasPermission()) body.addView(button("音声へのアクセスを許可",()->requestPermissions(new String[]{permission()},10)),0);
        } else {
            if(page.equals("lists")) body.addView(button("＋ プレイリストを作成",()->createList()));
            LinkedHashMap<String,ArrayList<Track>> groups=groups();
            if(!page.equals("lists")) { showGroupList(groups); return; }
            makeRows();
            for(String key:groups.keySet()) {
                ArrayList<Track> g=groups.get(key);
                if(page.equals("lists")) playlistRow(key,g.size());
                else row(groupTitle(key),g.size()+" 曲",()->{detail=key;render();});
            }
            if(groups.isEmpty()) empty("項目がありません");
        }
    }
    void makeRows() {
        ScrollView scroll=new ScrollView(this); listScroll=scroll; body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        rows=column(); scroll.addView(rows);
    }
    void showGroupList(LinkedHashMap<String,ArrayList<Track>> groups) {
        ListView list=new ListView(this);
        list.setDivider(new android.graphics.drawable.ColorDrawable(panel)); list.setDividerHeight(dp(1));
        body.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        ArrayList<String> keys=new ArrayList<>(groups.keySet());
        list.setAdapter(new android.widget.BaseAdapter() {
            public int getCount() { return keys.size(); }
            public Object getItem(int n) { return keys.get(n); }
            public long getItemId(int n) { return n; }
            public View getView(int n,View old,android.view.ViewGroup parent) {
                LinearLayout item=column(); item.setPadding(dp(16),dp(12),dp(12),dp(12));
                String key=keys.get(n);
                item.addView(label(groupTitle(key),17,fg));
                item.addView(label(groups.get(key).size()+" 曲",13,muted)); return item;
            }
        });
        list.setOnItemClickListener((p,v,n,id)->{detail=keys.get(n);render();});
    }
    void makeVirtualList() {
        virtualList=new ListView(this);
        virtualList.setDivider(new android.graphics.drawable.ColorDrawable(panel));
        virtualList.setDividerHeight(dp(1));
        body.addView(virtualList,new LinearLayout.LayoutParams(-1,0,1));
        trackAdapter=new TrackAdapter(); virtualList.setAdapter(trackAdapter);
    }
    class TrackAdapter extends android.widget.BaseAdapter {
        ArrayList<Track> items=new ArrayList<>();
        public int getCount() { return items.size(); }
        public Track getItem(int i) { return items.get(i); }
        public long getItemId(int i) { return getItem(i).id; }
        public View getView(int i,View old,android.view.ViewGroup parent) {
            Track t=getItem(i);
            if(selecting) {
                LinearLayout item=new LinearLayout(MainActivity.this); item.setGravity(Gravity.CENTER_VERTICAL);
                item.setPadding(dp(12),dp(8),dp(12),dp(8));
                TextView circle=label(selected.contains(t.id)?"●":"○",24,selected.contains(t.id)?accent:muted);
                item.addView(circle,dp(40),-2);
                LinearLayout info=column(); info.addView(label(t.title,17,fg));
                info.addView(label(t.artist+"  ·  "+t.album,13,muted)); weight(item,info);
                item.setOnClickListener(v->{
                    if(selected.contains(t.id)) selected.remove(t.id); else selected.add(t.id);
                    circle.setText(selected.contains(t.id)?"●":"○");
                    circle.setTextColor(selected.contains(t.id)?accent:muted);
                    if(selectAllLabel!=null) selectAllLabel.setText(allSelected()?"● すべて選択":"○ すべて選択");
                });
                return item;
            }
            View item=buildTrackRow(t,()->{
                if(service==null) return;
                if(page.equals("queue") && query.isEmpty()) service.playQueueId(t.id);
                else service.setQueue(new ArrayList<>(items),i);
            });
            item.setOnLongClickListener(v->{
                ArrayList<Track> source=page.equals("all")?tracks:
                    page.equals("queue") && service!=null?service.queueSnapshot():items;
                startSelection(t,source); return true;
            });
            return item;
        }
    }
    void searchLine(boolean refreshButton) {
        LinearLayout line=new LinearLayout(this); pad(line,8); body.addView(line);
        search=new EditText(this); search.setSingleLine(true); search.setTextColor(fg); search.setHintTextColor(muted);
        search.setHint("曲名・ファイル名を検索"); search.setText(query); weight(line,search);
        if(refreshButton) {
            TextView refresh=label("⟳",26,fg); refresh.setGravity(Gravity.CENTER);
            refresh.setContentDescription("一覧を更新");
            line.addView(refresh,dp(48),dp(48)); refresh.setOnClickListener(v->scan());
        }
        if(selecting) {
            TextView all=label(allSelected()?"● すべて選択":"○ すべて選択",15,fg);
            all.setGravity(Gravity.CENTER_VERTICAL); pad(all,12); body.addView(all);
            all.setOnClickListener(v->{
                ArrayList<Track> visible=scopeFiltered();
                boolean clear=allSelected();
                for(Track t:visible) { if(clear) selected.remove(t.id); else selected.add(t.id); }
                all.setText(allSelected()?"● すべて選択":"○ すべて選択");
                showTracks(scopeFiltered());
            });
            selectAllLabel=all;
        }
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int st,int count,int after) {}
            public void onTextChanged(CharSequence s,int st,int before,int count) {
                query=s.toString(); showTracks(scopeFiltered());
                if(selecting && selectAllLabel!=null) selectAllLabel.setText(allSelected()?"● すべて選択":"○ すべて選択");
            }
            public void afterTextChanged(Editable e) {}
        });
    }
    TextView selectAllLabel;
    boolean allSelected() {
        ArrayList<Track> visible=scopeFiltered();
        if(visible.isEmpty()) return false;
        for(Track t:visible) if(!selected.contains(t.id)) return false;
        return true;
    }
    void startSelection(Track t,ArrayList<Track> source) {
        int previousScroll=listScroll==null?0:listScroll.getScrollY();
        int first=virtualList==null?0:virtualList.getFirstVisiblePosition();
        int offset=virtualList==null || virtualList.getChildCount()==0?0:virtualList.getChildAt(0).getTop();
        selectionSource=new ArrayList<>(source);
        selecting=true; selected.clear(); selected.add(t.id); query=""; render();
        body.setFocusableInTouchMode(true); body.requestFocus();
        ScrollView restored=listScroll;
        if(restored!=null) restored.post(()->restored.scrollTo(0,previousScroll));
        ListView restoredList=virtualList;
        if(restoredList!=null) restoredList.post(()->restoredList.setSelectionFromTop(first,offset));
    }
    ArrayList<Track> scopeFiltered() {
        List<Track> source=selecting && selectionSource!=null?selectionSource:
            page.equals("queue")?(service==null?Collections.emptyList():service.queueSnapshot()):tracks;
        ArrayList<Track> out=new ArrayList<>(); String q=query.toLowerCase(Locale.ROOT);
        if(q.isEmpty()) { out.addAll(source); return out; }
        for(Track t:source) if(TrackIndex.matches(t,q)) out.add(t);
        return out;
    }
    void selectionOptions() {
        String[] options={"自分で選択","曲名・ファイル名で検索","すべて選択"};
        new AlertDialog.Builder(this).setTitle("一括選択").setItems(options,(d,i)->{
            selecting=true; selected.clear(); query="";
            if(i==2) for(Track t:scopeFiltered()) selected.add(t.id);
            render();
            if(i==1 && search!=null) {
                search.requestFocus();
                ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(search,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        }).show();
    }
    void endSelection() { selecting=false; choosingPlaylist=false; addingToPlaylist=null; selectionSource=null; selected.clear(); query=""; render(); }
    void removeSelected() {
        if(service!=null) service.removeFromQueue(new HashSet<>(selected));
        endSelection();
    }
    void addSelectedToList() {
        if(selected.isEmpty()) { Toast.makeText(this,"曲を選択してください",Toast.LENGTH_SHORT).show(); return; }
        choosingPlaylist=true; render();
    }
    void renderPlaylistPicker() {
        body.addView(button("＋ プレイリストを作成",()->createSelectedList()));
        makeRows();
        for(String name:playlists.keySet()) {
            row(name,playlists.get(name).size()+" 曲",()->addSelectionToList(name));
        }
        if(playlists.isEmpty()) empty("プレイリストがありません");
    }
    void addSelectionToList(String name) {
        ArrayList<Long> ids=playlists.get(name);
        if(ids==null) return;
        for(Long id:selected) if(!ids.contains(id)) ids.add(id);
        saveLists(); endSelection();
    }
    void createSelectedList() {
        EditText input=new EditText(this); input.setHint("プレイリスト名");
        new AlertDialog.Builder(this).setTitle("プレイリストを作成").setView(input)
            .setNegativeButton("取消",null).setPositiveButton("作成",(d,w)->{
                String name=input.getText().toString().trim();
                if(name.isEmpty() || playlists.containsKey(name)) {
                    Toast.makeText(this,"空欄または同名のリストです",Toast.LENGTH_SHORT).show(); return;
                }
                playlists.put(name,new ArrayList<>()); addSelectionToList(name);
            }).show();
    }
    ArrayList<Track> filtered() {
        ArrayList<Track> a=new ArrayList<>(); String q=query.toLowerCase(Locale.ROOT);
        for(Track t:tracks) if((t.title.toLowerCase(Locale.ROOT).contains(q) || t.filename.toLowerCase(Locale.ROOT).contains(q))) a.add(t); return a;
    }
    LinkedHashMap<String,ArrayList<Track>> groups() {
        LinkedHashMap<String,ArrayList<Track>> m=new LinkedHashMap<>();
        if(page.equals("lists")) {
            for(String n:playlists.keySet()) {
                ArrayList<Track> a=new ArrayList<>();
                for(Long id:playlists.get(n)) { Track t=tracksById.get(id); if(t!=null) a.add(t); }
                m.put(n,a);
            }
        } else {
            if(page.equals("albums") && albumCache!=null) return albumCache;
            if(page.equals("artists") && artistCache!=null) return artistCache;
            TreeMap<String,ArrayList<Track>> sorted=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for(Track t:tracks) {
                String k=page.equals("albums")?TrackIndex.albumKey(t.albumId,t.album):t.artist;
                if(!sorted.containsKey(k)) sorted.put(k,new ArrayList<>());
                sorted.get(k).add(t);
            }
            ArrayList<Map.Entry<String,ArrayList<Track>>> entries=new ArrayList<>(sorted.entrySet());
            entries.sort((a,b)->Integer.compare(b.getValue().size(),a.getValue().size()));
            for(Map.Entry<String,ArrayList<Track>> e:entries) m.put(e.getKey(),e.getValue());
            if(page.equals("albums")) albumCache=m;
            else if(page.equals("artists")) artistCache=m;
        }
        return m;
    }
    String groupTitle(String key) {
        if(key!=null && page.equals("albums")) {
            int separator=key.indexOf('|');
            if(separator>=0) return key.substring(separator+1);
        }
        return key;
    }
    void showDetail() {
        ArrayList<Track> a=groups().get(detail); if(a==null) a=new ArrayList<>();
        if(page.equals("lists")) {
            body.addView(button("曲を追加",()->beginPlaylistSelection()));
            body.addView(button("プレイリストを削除",()->deleteList()));
        }
        makeVirtualList();
        showTracks(a);
    }
    void beginPlaylistSelection() {
        if(detail==null) return;
        addingToPlaylist=detail; selecting=true; selected.clear(); query="";
        selectionSource=new ArrayList<>(tracks); render();
    }
    void finishPlaylistSelection() {
        ArrayList<Long> ids=playlists.get(addingToPlaylist);
        if(ids!=null) {
            for(Long id:selected) if(!ids.contains(id)) ids.add(id);
            saveLists();
        }
        endSelection();
    }
    void showTracks(ArrayList<Track> a) {
        if(virtualList!=null && trackAdapter!=null) {
            trackAdapter.items=new ArrayList<>(a); trackAdapter.notifyDataSetChanged(); return;
        }
        if(rows==null) return; rows.removeAllViews();
        TextView count=label(a.size()+" 曲",13,muted); pad(count,10); rows.addView(count);
        for(int i=0;i<a.size();i++) {
            final int n=i;
            Track t=a.get(i);
            if(selecting) {
                LinearLayout item=new LinearLayout(this); item.setGravity(Gravity.CENTER_VERTICAL);
                item.setPadding(dp(12),dp(8),dp(12),dp(8));
                TextView circle=label(selected.contains(t.id)?"●":"○",24,selected.contains(t.id)?accent:muted);
                item.addView(circle,dp(40),-2);
                LinearLayout info=column();
                TextView name=label(t.title,17,fg); name.setSingleLine(); name.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(name); info.addView(label(t.artist+"  ·  "+t.album,13,muted));
                weight(item,info); rows.addView(item);
                item.setOnClickListener(v->{
                    if(selected.contains(t.id)) selected.remove(t.id); else selected.add(t.id);
                    circle.setText(selected.contains(t.id)?"●":"○");
                    circle.setTextColor(selected.contains(t.id)?accent:muted);
                    if(selectAllLabel!=null) selectAllLabel.setText(allSelected()?"● すべて選択":"○ すべて選択");
                });
                continue;
            }
            trackRow(t,()->{
                if(service==null) return;
                if(page.equals("queue")) service.playQueueIndex(n);
                else if(page.equals("all")) service.setQueue(tracks,tracks.indexOf(t));
                else service.setQueue(a,n);
            });
            View item=rows.getChildAt(rows.getChildCount()-2);
            item.setOnLongClickListener(v->{
                ArrayList<Track> source=page.equals("all")?tracks:
                    page.equals("queue") && service!=null?service.queueSnapshot():a;
                startSelection(t,source); return true;
            });
        }
        if(a.isEmpty()) empty("音声ファイルがありません");
    }
    void trackRow(Track t,Runnable click) {
        rows.addView(buildTrackRow(t,click));
        View divider=new View(this); divider.setBackgroundColor(panel); rows.addView(divider,-1,dp(1));
    }
    View buildTrackRow(Track t,Runnable click) {
        LinearLayout line=new LinearLayout(this); line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(16),dp(8),dp(8),dp(8));
        LinearLayout info=column();
        TextView title=label(t.title,17,fg); title.setSingleLine(); title.setEllipsize(TextUtils.TruncateAt.END);
        TextView sub=label(t.artist+"  ·  "+t.album+"  ·  "+time(t.duration),13,muted);
        sub.setSingleLine(); sub.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(title); info.addView(sub);
        line.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        TextView menu=label("⋯",26,fg); menu.setGravity(Gravity.CENTER);
        menu.setContentDescription("曲のメニュー");
        line.addView(menu,dp(48),dp(48));
        menu.setOnClickListener(v->{
            PopupMenu popup=new PopupMenu(this,menu);
            popup.getMenu().add("プレイリストに追加").setOnMenuItemClickListener(i->{addToList(t);return true;});
            popup.getMenu().add("キューに追加").setOnMenuItemClickListener(i->{if(service!=null) service.enqueue(t);return true;});
            if(service!=null && service.queueSnapshot().stream().anyMatch(item->item.id==t.id))
                popup.getMenu().add("キューから削除").setOnMenuItemClickListener(i->{service.removeFromQueue(Collections.singleton(t.id));return true;});
            popup.getMenu().add("端末から削除").setOnMenuItemClickListener(i->{deleteTrack(t);return true;});
            popup.show();
        });
        line.setOnClickListener(v->click.run());
        return line;
    }
    Track pendingDelete;
    void deleteTrack(Track t) {
        pendingDelete=t;
        if(Build.VERSION.SDK_INT>=30) {
            try {
                android.app.PendingIntent request=MediaStore.createDeleteRequest(getContentResolver(),Collections.singletonList(t.uri));
                startIntentSenderForResult(request.getIntentSender(),31,null,0,0,0);
            } catch(Exception e) { Toast.makeText(this,"削除要求を送信できませんでした",Toast.LENGTH_LONG).show(); }
            return;
        }
        if(Build.VERSION.SDK_INT<=28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},32); return;
        }
        legacyDelete(t);
    }
    void legacyDelete(Track t) {
        try {
            getContentResolver().delete(t.uri,null,null); finishDelete();
        } catch(SecurityException e) {
            if(Build.VERSION.SDK_INT>=29 && e instanceof android.app.RecoverableSecurityException) {
                try {
                    startIntentSenderForResult(((android.app.RecoverableSecurityException)e).getUserAction().getActionIntent().getIntentSender(),29,null,0,0,0);
                } catch(Exception ex) { Toast.makeText(this,"削除要求を送信できませんでした",Toast.LENGTH_LONG).show(); }
            } else Toast.makeText(this,"削除する権限がありません",Toast.LENGTH_LONG).show();
        } catch(Exception e) { Toast.makeText(this,"削除できませんでした",Toast.LENGTH_LONG).show(); }
    }
    void finishDelete() {
        if(pendingDelete!=null) {
            if(service!=null) service.removeFromQueue(Collections.singleton(pendingDelete.id));
            for(ArrayList<Long> ids:playlists.values()) ids.remove(Long.valueOf(pendingDelete.id));
            saveLists(); pendingDelete=null;
        }
        scan();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(result==RESULT_OK && pendingDelete!=null) {
            if(request==31) finishDelete();
            else if(request==29) legacyDelete(pendingDelete);
        }
    }
    void row(String title,String sub,Runnable click) {
        LinearLayout l=column(); l.setPadding(dp(16),dp(12),dp(12),dp(12));
        TextView a=label(title,17,fg); a.setSingleLine(); a.setEllipsize(TextUtils.TruncateAt.END);
        TextView b=label(sub,13,muted); b.setSingleLine(); b.setEllipsize(TextUtils.TruncateAt.END);
        l.addView(a); l.addView(b); l.setOnClickListener(v->click.run()); rows.addView(l);
        View line=new View(this); line.setBackgroundColor(panel); rows.addView(line,-1,dp(1));
    }
    void playlistRow(String name,int count) {
        LinearLayout line=new LinearLayout(this); line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(16),dp(8),dp(8),dp(8)); line.setTag(name);
        LinearLayout info=column();
        TextView title=label(name,17,fg); title.setSingleLine(); title.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(title); info.addView(label(count+" 曲",13,muted));
        weight(line,info);
        TextView handle=label("☰",23,muted); handle.setGravity(Gravity.CENTER);
        handle.setContentDescription("長押しして並べ替え");
        line.addView(handle,dp(48),dp(48));
        line.setOnClickListener(v->{detail=name;render();});
        line.setOnLongClickListener(v->{ playlistActions(name); return true; });
        rows.addView(line);
        View divider=new View(this); divider.setBackgroundColor(panel); rows.addView(divider,-1,dp(1));
        handle.setOnTouchListener(new View.OnTouchListener() {
            float downY;
            final Runnable hold=()->{
                draggingPlaylist=true; swipeEligible=false;
                line.setAlpha(0.75f); line.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                handle.getParent().requestDisallowInterceptTouchEvent(true);
            };
            public boolean onTouch(View v,MotionEvent e) {
                switch(e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY=e.getRawY(); v.postDelayed(hold,ViewConfiguration.getLongPressTimeout()); return true;
                case MotionEvent.ACTION_MOVE:
                    float dy=e.getRawY()-downY;
                    if(!draggingPlaylist) {
                        if(Math.abs(dy)>ViewConfiguration.get(MainActivity.this).getScaledTouchSlop()) v.removeCallbacks(hold);
                        return true;
                    }
                    line.setTranslationY(dy);
                    if(listScroll!=null) {
                        int[] p=new int[2]; listScroll.getLocationOnScreen(p);
                        if(e.getRawY()<p[1]+dp(36)) listScroll.scrollBy(0,-dp(12));
                        else if(e.getRawY()>p[1]+listScroll.getHeight()-dp(36)) listScroll.scrollBy(0,dp(12));
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.removeCallbacks(hold);
                    if(draggingPlaylist) {
                        draggingPlaylist=false; line.setTranslationY(0); line.setAlpha(1);
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                        if(e.getActionMasked()==MotionEvent.ACTION_UP) movePlaylist(name,e.getRawY());
                    }
                    return true;
                default: return true;
                }
            }
        });
    }
    void playlistActions(String name) {
        new AlertDialog.Builder(this).setTitle(name)
            .setItems(new String[]{"名称変更","削除"},(d,i)->{
                if(i==0) renamePlaylist(name);
                else new AlertDialog.Builder(this).setTitle("プレイリストを削除しますか？")
                    .setNegativeButton("取消",null).setPositiveButton("削除",(a,b)->{
                        playlists.remove(name); saveLists(); render();
                    }).show();
            }).show();
    }
    void renamePlaylist(String oldName) {
        EditText input=new EditText(this); input.setText(oldName); input.setSelection(oldName.length());
        new AlertDialog.Builder(this).setTitle("名称変更").setView(input)
            .setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->{
                String name=input.getText().toString().trim();
                if(name.isEmpty() || (!name.equals(oldName) && playlists.containsKey(name))) {
                    Toast.makeText(this,"空欄または同名のリストです",Toast.LENGTH_SHORT).show(); return;
                }
                LinkedHashMap<String,ArrayList<Long>> renamed=new LinkedHashMap<>();
                for(String key:playlists.keySet()) renamed.put(key.equals(oldName)?name:key,playlists.get(key));
                playlists.clear(); playlists.putAll(renamed); saveLists(); render();
            }).show();
    }
    void movePlaylist(String name,float y) {
        ArrayList<String> names=new ArrayList<>(playlists.keySet());
        String target=null; float best=Float.MAX_VALUE;
        for(int i=0;i<rows.getChildCount();i++) {
            View child=rows.getChildAt(i);
            if(!(child.getTag() instanceof String)) continue;
            int[] p=new int[2]; child.getLocationOnScreen(p);
            float distance=Math.abs(y-(p[1]-child.getTranslationY()+child.getHeight()/2f));
            if(distance<best) { best=distance; target=(String)child.getTag(); }
        }
        if(target==null || target.equals(name)) return;
        int destination=names.indexOf(target); names.remove(name);
        names.add(Math.max(0,Math.min(destination,names.size())),name);
        LinkedHashMap<String,ArrayList<Long>> ordered=new LinkedHashMap<>();
        for(String key:names) ordered.put(key,playlists.get(key));
        playlists.clear(); playlists.putAll(ordered); saveLists(); render();
    }
    void empty(String s) { TextView t=label(s,15,muted); pad(t,16); rows.addView(t); }
    String time(long ms) { long s=Math.max(0,ms/1000); return String.format(Locale.ROOT,"%d:%02d",s/60,s%60); }
    SeekBar seek; TextView progress;
    void renderPlayer() {
        if(playerBar==null) return;
        playerBar.removeAllViews(); pad(playerBar,10);
        Track t=service==null?null:service.current();
        TextView title=label(t==null?"キューを表示":t.title+"  ▴",16,fg); title.setSingleLine(); title.setEllipsize(TextUtils.TruncateAt.END); playerBar.addView(title);
        title.setOnClickListener(v->{selecting=false;selected.clear();page="queue";detail=null;query="";render();});
        progress=label("",12,muted); playerBar.addView(progress);
        seek=new SeekBar(this); seek.setProgressTintList(android.content.res.ColorStateList.valueOf(accent)); playerBar.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s,int p,boolean user) { if(user&&service!=null) service.seek(p); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {}
        });
        LinearLayout controls=new LinearLayout(this); playerBar.addView(controls);
        weight(controls,button("|◀",()->{if(service!=null)service.previous();}));
        weight(controls,button(service!=null&&service.playing()?"一時停止":"再生",()->{if(service!=null){if(service.playing())service.pause();else service.resume();}}));
        weight(controls,button("▶|",()->{if(service!=null)service.next();}));
        String[] modes={"通常","一曲ループ","シャッフルループ","全曲ループ"};
        weight(controls,button(modes[service==null?0:service.mode],()->{if(service!=null)service.cycleMode();}));
        renderProgress();
    }
    void renderProgress() {
        if(seek==null||progress==null) return;
        int d=service==null?0:Math.max(0,service.duration()), p=service==null?0:service.position();
        seek.setMax(Math.max(1,d)); seek.setProgress(p); progress.setText(time(p)+" / "+time(d));
    }
    void readPlaylists() {
        try {
            JSONObject o=new JSONObject(getSharedPreferences("lists",0).getString("data","{}"));
            Iterator<String> it=o.keys(); while(it.hasNext()) {
                String k=it.next(); JSONArray arr=o.getJSONArray(k); ArrayList<Long> ids=new ArrayList<>();
                for(int i=0;i<arr.length();i++) ids.add(arr.getLong(i)); playlists.put(k,ids);
            }
        } catch(JSONException ignored) {}
    }
    void saveLists() {
        JSONObject o=new JSONObject();
        try { for(String k:playlists.keySet()) o.put(k,new JSONArray(playlists.get(k))); } catch(JSONException ignored) {}
        getSharedPreferences("lists",0).edit().putString("data",o.toString()).apply();
    }
    void createList() {
        EditText input=new EditText(this); input.setHint("名前");
        new AlertDialog.Builder(this).setTitle("プレイリストを作成").setView(input).setNegativeButton("取消",null)
            .setPositiveButton("作成",(d,w)->{
                String n=input.getText().toString().trim();
                if(n.isEmpty()||playlists.containsKey(n)) { Toast.makeText(this,"空欄または同名のリストです",Toast.LENGTH_SHORT).show(); return; }
                playlists.put(n,new ArrayList<>());saveLists();detail=n;render();
            }).show();
    }
    void editList(boolean unused) {
        if(detail==null) return;
        ArrayList<Long> ids=playlists.get(detail); if(ids==null) return;
        String[] names=new String[tracks.size()]; boolean[] checked=new boolean[tracks.size()];
        for(int i=0;i<tracks.size();i++) { Track t=tracks.get(i); names[i]=t.title+" — "+t.artist; checked[i]=ids.contains(t.id); }
        new AlertDialog.Builder(this).setTitle("曲を選択").setMultiChoiceItems(names,checked,(d,i,c)->checked[i]=c)
            .setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->{
                ids.clear(); for(int i=0;i<tracks.size();i++) if(checked[i])ids.add(tracks.get(i).id);
                saveLists();render();
            }).show();
    }
    void addToList(Track t) {
        String[] names=playlists.keySet().toArray(new String[0]);
        if(names.length==0) { Toast.makeText(this,"先にプレイリストを作成してください",Toast.LENGTH_SHORT).show(); return; }
        new AlertDialog.Builder(this).setTitle("追加先を選択").setItems(names,(d,i)->{
            ArrayList<Long> ids=playlists.get(names[i]); if(!ids.contains(t.id)) ids.add(t.id); saveLists();
        }).show();
    }
    void deleteList() {
        new AlertDialog.Builder(this).setTitle("プレイリストを削除しますか？").setNegativeButton("取消",null)
            .setPositiveButton("削除",(d,w)->{playlists.remove(detail);saveLists();detail=null;render();}).show();
    }
    boolean navigateBack() {
        if(choosingPlaylist) { choosingPlaylist=false; render(); return true; }
        if(selecting) { endSelection(); return true; }
        if(page.equals("queue")) { page="all"; query=""; render(); return true; }
        if(detail!=null) { detail=null; render(); return true; }
        if(!page.equals("all")) { page="all"; query=""; render(); return true; }
        return false;
    }
    @Override public void onDestroy() {
        libraryWorker.shutdownNow();
        if(ads!=null) ads.destroy();
        handler.removeCallbacks(tick); if(service!=null) service.listener=null;
        if(bound) unbindService(connection); super.onDestroy();
    }
    @Override protected void onResume() { super.onResume(); if(ads!=null) ads.resume(); }
    @Override protected void onPause() { if(ads!=null) ads.pause(); super.onPause(); }
}
