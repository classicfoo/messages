package com.classicfoo.messages;

import android.Manifest;
import android.app.*;
import android.app.role.RoleManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final int BG=0xfffafafa, WHITE=0xffffffff, INK=0xff171717, MUTED=0xff696969, LINE=0xffe3e3e3;
    private static final int ASK_ROLE=21, ASK_SMS=22, ASK_CONTACTS=23, ASK_NOTIFICATIONS=24, PICK_CONTACT=25;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ExecutorService inboxIO=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean demo,unreadOnly,observing,resumed,requesting,notificationAsked;
    private String screen="setup",query="",address="",name="";
    private long thread=-1;
    private int chatRequest;
    private List<SmsStore.ThreadRow> inboxCache;
    private boolean inboxLoading, inboxDirty=true, destroyed;
    private ListView inboxView;
    private InboxAdapter inboxAdapter;
    private TextView inboxEmpty;
    private long anchorThread=-1;
    private int anchorPosition=0,anchorTop=0;
    private FrameLayout root;
    private LinearLayout chat;
    private ScrollView chatScroll;
    private EditText input,recipient;
    private ImageButton sendButton;
    private final Map<Long,ArrayList<SmsStore.Msg>> demoMessages=new LinkedHashMap<>();
    private final Map<Long,String> demoNames=new HashMap<>();
    private long demoNext=100;
    private final ContentObserver observer=new ContentObserver(main){@Override public void onChange(boolean self){
        if(!resumed||demo)return;
        invalidateInbox();
        if("chat".equals(screen)){main.removeCallbacks(refreshTask);main.postDelayed(refreshTask,180);}
    }};
    private final Runnable refreshTask=()->{if("chat".equals(screen))loadChat(false);};
    private final Runnable refreshInboxTask=()->{if(resumed&&!demo)loadInbox();};
    private void invalidateInbox(){
        inboxDirty=true;
        main.removeCallbacks(refreshInboxTask);
        if(resumed&&!demo)main.postDelayed(refreshInboxTask,350);
    }

    int dp(float n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private GradientDrawable fill(int color,int stroke,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;}
    private TextView text(String s,int size,int color,boolean medium){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(medium)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;}
    private LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void space(LinearLayout l,int h){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}
    private void line(LinearLayout l){View v=new View(this);v.setBackgroundColor(LINE);l.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    private void weight(LinearLayout r,View v){r.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    private ImageButton icon(int res,String description,Runnable act){ImageButton b=new ImageButton(this);b.setImageResource(res);b.setImageTintList(android.content.res.ColorStateList.valueOf(INK));b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);b.setContentDescription(description);b.setBackground(fill(BG,0,24));b.setOnClickListener(v->act.run());return b;}
    private void addIcon(LinearLayout r,ImageButton b){r.addView(b,new LinearLayout.LayoutParams(dp(46),dp(46)));}
    private Button button(String s,boolean primary,Runnable act){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setTextSize(15);b.setTextColor(primary?WHITE:INK);b.setBackground(fill(primary?INK:0xffeeeeee,0,26));b.setStateListAnimator(null);b.setOnClickListener(v->act.run());return b;}
    private void banner(LinearLayout parent,String s){TextView t=text(s,12,MUTED,false);t.setGravity(Gravity.CENTER);t.setPadding(dp(12),dp(7),dp(12),dp(7));t.setBackgroundColor(0xfff0f0f0);parent.addView(t,new LinearLayout.LayoutParams(-1,-2));}
    private LinearLayout base(){chatRequest++;root=new FrameLayout(this);root.setBackgroundColor(BG);LinearLayout page=col();root.addView(page,new FrameLayout.LayoutParams(-1,-1));if(Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets b=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());v.setPadding(b.left,b.top,b.right,b.bottom);return i;});getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);setContentView(root);root.requestApplyInsets();return page;}
    private TextView avatar(String n,int size){TextView a=text(SmsLogic.initials(n),size,0xff444444,true);a.setGravity(Gravity.CENTER);a.setBackground(fill(0xffe7e7e7,0,30));return a;}
    private void hideKeyboard(){View f=getCurrentFocus();if(f!=null)((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(f.getWindowToken(),0);}
    private void warn(String s){new AlertDialog.Builder(this).setMessage(s).setPositiveButton("OK",null).show();}
    private boolean realReady(){return SmsStore.ready(this);}
    @Override public void onCreate(Bundle b){super.onCreate(b);seedDemo();if(realReady()){demo=false;showInbox();handleIntent(getIntent());}else showSetup();}
    @Override protected void onResume(){super.onResume();resumed=true;if(!demo&&!requesting){if(realReady()){if("setup".equals(screen))showInbox();registerObserver();if(inboxCache!=null)invalidateInbox();main.post(refreshTask);}else if(!"setup".equals(screen))showSetup();}}
    @Override protected void onPause(){resumed=false;main.removeCallbacks(refreshTask);main.removeCallbacks(refreshInboxTask);unregisterObserver();super.onPause();}
    @Override protected void onDestroy(){destroyed=true;io.shutdownNow();inboxIO.shutdownNow();inboxCache=null;main.removeCallbacksAndMessages(null);super.onDestroy();}
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);if(realReady()){demo=false;handleIntent(i);}}
    private void registerObserver(){if(observing||demo||!realReady())return;try{getContentResolver().registerContentObserver(SmsStore.SMS,true,observer);observing=true;}catch(RuntimeException ignored){}}
    private void unregisterObserver(){if(observing){getContentResolver().unregisterContentObserver(observer);observing=false;}}
    private void showSetup(){
        screen="setup";demo=false;inboxCache=null;inboxDirty=true;resetInboxPosition();LinearLayout page=base();
        ScrollView scroll=new ScrollView(this);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));LinearLayout c=col();c.setPadding(dp(24),dp(26),dp(24),dp(26));scroll.addView(c);
        TextView title=text("Messages",34,INK,true);c.addView(title);space(c,6);c.addView(text("Simple, local SMS",19,MUTED,false));space(c,24);
        c.addView(text("SMS test version",20,INK,true));space(c,8);c.addView(text("Send and receive standard texts using your existing Android SMS database. No uploads or account required.",16,INK,false));space(c,16);
        TextView warning=text("Important: MMS picture/group messages and RCS are not supported. Do not use this as your only messaging app until you have tested SMS on your phone. You can switch back to your previous messaging app in Android settings.",14,INK,false);warning.setPadding(dp(14),dp(14),dp(14),dp(14));warning.setBackground(fill(0xffeeeeee,LINE,12));c.addView(warning);
        space(c,22);
        c.addView(button(SmsStore.role(this)?"Grant SMS access":"Set as default SMS app",true,this::askRole),new LinearLayout.LayoutParams(-1,dp(54)));
        space(c,12);c.addView(button("Try sample conversations",false,()->{demo=true;showInbox();}),new LinearLayout.LayoutParams(-1,dp(52)));
        space(c,16);c.addView(text("Your current messaging app remains unchanged until you explicitly choose Messages in Android’s default-app prompt.",13,MUTED,false));
    }
    private void askRole(){
        if(SmsStore.role(this)){requestSms();return;}
        RoleManager rm=getSystemService(RoleManager.class);
        if(rm==null||!rm.isRoleAvailable(RoleManager.ROLE_SMS)){warn("This Android device does not expose the default SMS role.");return;}
        new AlertDialog.Builder(this).setTitle("Test standard SMS only").setMessage("Changing the default SMS app can affect MMS and RCS. Only continue for a controlled SMS test and switch back afterwards. Messages will not send anything until you tap Send.").setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,w)->{requesting=true;startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_SMS),ASK_ROLE);}).show();
    }
    private void requestSms(){
        ArrayList<String> p=new ArrayList<>();
        for(String perm:new String[]{Manifest.permission.READ_SMS,Manifest.permission.RECEIVE_SMS,Manifest.permission.SEND_SMS,Manifest.permission.RECEIVE_MMS,Manifest.permission.RECEIVE_WAP_PUSH})if(checkSelfPermission(perm)!=PackageManager.PERMISSION_GRANTED)p.add(perm);
        if(!p.isEmpty()){requesting=true;requestPermissions(p.toArray(new String[0]),ASK_SMS);}
        else completeSetup();
    }
    private void completeSetup(){requesting=false;if(realReady()){demo=false;showInbox();registerObserver();handleIntent(getIntent());if(Build.VERSION.SDK_INT>=33&&!notificationAsked&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){notificationAsked=true;requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},ASK_NOTIFICATIONS);}}else showSetup();}
    @Override public void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(req==ASK_ROLE){requesting=false;if(result==RESULT_OK&&SmsStore.role(this))requestSms();else showSetup();}else if(req==PICK_CONTACT&&result==RESULT_OK&&data!=null&&data.getData()!=null&&recipient!=null){try(Cursor c=getContentResolver().query(data.getData(),new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER},null,null,null)){if(c!=null&&c.moveToFirst())recipient.setText(c.getString(0));}catch(RuntimeException ex){warn("Couldn't read the selected contact. Enter the number instead.");}}}
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] g){super.onRequestPermissionsResult(req,p,g);if(req==ASK_SMS)completeSetup();else if(req==ASK_CONTACTS){invalidateInbox();showInbox();}}
    private void header(LinearLayout page,String title,String sub,boolean back,Runnable menuAction){
        LinearLayout h=row();h.setPadding(dp(14),dp(12),dp(14),dp(6));if(back)addIcon(h,icon(R.drawable.ic_back,"Back",this::back));
        LinearLayout label=col();TextView t=text(title,back?21:29,INK,true);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);label.addView(t);if(sub!=null){TextView s=text(sub,12,MUTED,false);s.setSingleLine();label.addView(s);}weight(h,label);
        if(menuAction!=null)addIcon(h,icon(R.drawable.ic_more,"More options",menuAction));page.addView(h);
    }
    private void showInbox(){
        screen="inbox";if(!demo&&!realReady()){showSetup();return;}
        LinearLayout page=base();if(demo)banner(page,"Sample conversations · no real SMS");
        header(page,"Messages",null,false,this::inboxMenu);
        if(!demo){int mms=getSharedPreferences("settings",MODE_PRIVATE).getInt("mmsPending",0);if(mms>0)banner(page,"Unsupported MMS received. Switch to your previous messaging app.");}
        LinearLayout searchRow=row();searchRow.setPadding(dp(12),0,dp(12),0);searchRow.setBackground(fill(0xffeeeeee,0,13));
        ImageView search=new ImageView(this);search.setImageResource(R.drawable.ic_search);search.setColorFilter(MUTED);searchRow.addView(search,new LinearLayout.LayoutParams(dp(24),dp(24)));
        EditText q=new EditText(this);q.setSingleLine();q.setTextSize(15);q.setHint("Search messages");q.setPadding(dp(10),0,dp(8),0);q.setBackgroundColor(android.graphics.Color.TRANSPARENT);q.setText(query);weight(searchRow,q);
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,dp(48));sp.setMargins(dp(20),dp(5),dp(20),dp(12));page.addView(searchRow,sp);
        LinearLayout tabs=row();tabs.setPadding(dp(20),0,dp(20),dp(10));Button all=button("All",!unreadOnly,()->{unreadOnly=false;resetInboxPosition();showInbox();}),unread=button("Unread",unreadOnly,()->{unreadOnly=true;resetInboxPosition();showInbox();});tabs.addView(all,new LinearLayout.LayoutParams(dp(76),dp(38)));LinearLayout.LayoutParams up=new LinearLayout.LayoutParams(dp(100),dp(38));up.leftMargin=dp(8);tabs.addView(unread,up);page.addView(tabs);
        FrameLayout content=new FrameLayout(this);page.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        inboxView=new ListView(this);inboxView.setDivider(new android.graphics.drawable.ColorDrawable(LINE));inboxView.setDividerHeight(dp(1));inboxView.setClipToPadding(false);inboxView.setPadding(0,0,0,dp(82));inboxView.setCacheColorHint(BG);
        inboxView.setBackgroundColor(BG);content.addView(inboxView,new FrameLayout.LayoutParams(-1,-1));
        inboxEmpty=empty("Loading conversations…");content.addView(inboxEmpty,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        inboxAdapter=new InboxAdapter();inboxView.setAdapter(inboxAdapter);inboxView.setEmptyView(inboxEmpty);
        inboxView.setOnItemClickListener((parent,v,pos,id)->{SmsStore.ThreadRow r=inboxAdapter.getItem(pos);captureInboxPosition();hideKeyboard();openThread(r.id,r.address,r.name);});
        Button compose=button("New message",true,()->{captureInboxPosition();hideKeyboard();showCompose("", "");});compose.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_compose,0,0,0);compose.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(WHITE));compose.setCompoundDrawablePadding(dp(8));compose.setPadding(dp(19),0,dp(19),0);
        FrameLayout.LayoutParams fp=new FrameLayout.LayoutParams(-2,dp(54),Gravity.BOTTOM|Gravity.END);fp.setMargins(0,0,dp(20),dp(20));content.addView(compose,fp);compose.setElevation(dp(5));
        q.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int count,int after){}public void onTextChanged(CharSequence s,int st,int before,int count){query=s.toString();resetInboxPosition();renderCached(false);}public void afterTextChanged(Editable e){}});
        page.setFocusableInTouchMode(true);page.requestFocus();loadInbox();registerObserver();
    }
    private void resetInboxPosition(){anchorThread=-1;anchorPosition=0;anchorTop=0;}
    private void captureInboxPosition(){
        if(inboxView==null||inboxAdapter==null||inboxAdapter.getCount()==0)return;
        anchorPosition=inboxView.getFirstVisiblePosition();
        View first=inboxView.getChildAt(0);anchorTop=first==null?0:first.getTop();
        if(anchorPosition>=0&&anchorPosition<inboxAdapter.getCount())anchorThread=inboxAdapter.getItem(anchorPosition).id;
    }
    private void restoreInboxPosition(){
        if(inboxView==null||inboxAdapter==null||inboxAdapter.getCount()==0)return;
        int index=Math.max(0,Math.min(anchorPosition,inboxAdapter.getCount()-1));
        if(anchorThread>=0)for(int i=0;i<inboxAdapter.getCount();i++)if(inboxAdapter.getItem(i).id==anchorThread){index=i;break;}
        inboxView.setSelectionFromTop(index,anchorTop);
    }
    private void renderCached(boolean preserve){
        if(!"inbox".equals(screen)||inboxAdapter==null)return;
        if(demo){renderInbox(demoInbox(query,unreadOnly),preserve);return;}
        if(inboxCache!=null)renderInbox(SmsStore.filter(inboxCache,query,unreadOnly),preserve);
        else inboxEmpty.setText("Loading conversations…");
    }
    private void loadInbox(){
        if(destroyed)return;
        if(demo){renderCached(true);return;}
        if(!realReady()){inboxCache=null;inboxDirty=true;return;}
        renderCached(true);
        if(inboxLoading||(!inboxDirty&&inboxCache!=null))return;
        inboxLoading=true;inboxDirty=false;
        // Independent worker: scanning a large inbox cannot block opening an individual conversation.
        inboxIO.execute(()->{
            List<SmsStore.ThreadRow> rows=null;
            try{rows=SmsStore.snapshot(this);}catch(RuntimeException ignored){}
            final List<SmsStore.ThreadRow> result=rows;
            main.post(()->{
                inboxLoading=false;if(destroyed)return;
                if(!realReady()){inboxCache=null;inboxDirty=true;return;}
                if(result!=null){inboxCache=result;renderCached(true);}
                else {inboxDirty=true;if(inboxCache==null&&"inbox".equals(screen)&&inboxEmpty!=null)inboxEmpty.setText("Couldn't read messages. Check SMS permission.");}
                if(result!=null&&inboxDirty&&resumed)main.postDelayed(refreshInboxTask,350);
            });
        });
    }
    private TextView empty(String s){TextView t=text(s,15,MUTED,false);t.setGravity(Gravity.CENTER);t.setPadding(dp(20),dp(44),dp(20),dp(24));return t;}
    private void renderInbox(List<SmsStore.ThreadRow> rows,boolean preserve){
        if(!"inbox".equals(screen)||inboxAdapter==null)return;
        if(preserve)captureInboxPosition();
        inboxAdapter.replace(rows);
        inboxEmpty.setText(query.isEmpty()?(unreadOnly?"No unread messages":"No messages yet"):"No matching messages");
        restoreInboxPosition();
    }
    private boolean hasUnread(long id){
        if(inboxCache==null)return true;
        for(SmsStore.ThreadRow r:inboxCache)if(r.id==id)return r.unread;
        return true;
    }
    private void cachedRead(long id,boolean read){
        if(inboxCache!=null)for(SmsStore.ThreadRow r:inboxCache)if(r.id==id){r.unread=!read;break;}
    }
    private class InboxAdapter extends BaseAdapter{
        private List<SmsStore.ThreadRow> rows=Collections.emptyList();
        void replace(List<SmsStore.ThreadRow> fresh){rows=fresh;notifyDataSetChanged();}
        @Override public int getCount(){return rows.size();}
        @Override public SmsStore.ThreadRow getItem(int i){return rows.get(i);}
        @Override public long getItemId(int i){return rows.get(i).id;}
        @Override public boolean hasStableIds(){return true;}
        @Override public View getView(int pos,View recycled,ViewGroup parent){
            RowHolder h;
            if(recycled==null){
                LinearLayout item=row();item.setPadding(dp(20),dp(13),dp(20),dp(13));item.setMinimumHeight(dp(80));item.setBackgroundColor(BG);
                TextView a=avatar("",17);item.addView(a,new LinearLayout.LayoutParams(dp(44),dp(44)));
                LinearLayout details=col();LinearLayout.LayoutParams d=new LinearLayout.LayoutParams(0,-2,1);d.leftMargin=dp(13);item.addView(details,d);
                TextView title=text("",16,INK,true);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);details.addView(title);
                TextView preview=text("",14,MUTED,false);preview.setSingleLine();preview.setEllipsize(TextUtils.TruncateAt.END);space(details,4);details.addView(preview);
                LinearLayout meta=col();meta.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);TextView time=text("",12,MUTED,false);meta.addView(time);space(meta,6);View dot=new View(MainActivity.this);dot.setBackground(fill(INK,0,5));meta.addView(dot,new LinearLayout.LayoutParams(dp(8),dp(8)));item.addView(meta,new LinearLayout.LayoutParams(dp(73),-2));
                h=new RowHolder(a,title,preview,time,dot);item.setTag(h);recycled=item;
            }else h=(RowHolder)recycled.getTag();
            SmsStore.ThreadRow r=getItem(pos);
            h.avatar.setText(SmsLogic.initials(r.name));h.title.setText(r.name);h.title.setTypeface(r.unread?Typeface.DEFAULT_BOLD:Typeface.create("sans-serif-medium",Typeface.NORMAL));
            h.preview.setText((r.type==1?"":"You: ")+r.body);h.preview.setTextColor(r.unread?INK:MUTED);h.preview.setTypeface(Typeface.create(r.unread?"sans-serif-medium":"sans-serif",Typeface.NORMAL));h.time.setText(shortDate(r.date));h.dot.setVisibility(r.unread?View.VISIBLE:View.INVISIBLE);
            return recycled;
        }
    }
    private static final class RowHolder {
        final TextView avatar,title,preview,time;final View dot;
        RowHolder(TextView a,TextView t,TextView p,TextView ti,View d){avatar=a;title=t;preview=p;time=ti;dot=d;}
    }
    private String shortDate(long ms){ZonedDateTime dt=Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault());LocalDate now=LocalDate.now();if(dt.toLocalDate().equals(now))return dt.format(DateTimeFormatter.ofPattern("h:mm a",Locale.getDefault())).toLowerCase(Locale.getDefault());if(dt.toLocalDate().equals(now.minusDays(1)))return "Yesterday";return dt.format(DateTimeFormatter.ofPattern("d MMM",Locale.getDefault()));}
    private String fullDate(long ms){return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE, d MMM · h:mm a",Locale.getDefault()));}
    private void inboxMenu(){
        ArrayList<String> options=new ArrayList<>(Arrays.asList("Mark all as read","Allow contact names","Android notification settings","Default messaging app settings"));
        if(demo)options.add("Exit sample mode");
        new AlertDialog.Builder(this).setItems(options.toArray(new String[0]),(d,w)->{
            switch(w){
                case 0: if(demo){for(ArrayList<SmsStore.Msg> ms:demoMessages.values())for(SmsStore.Msg m:ms)m.unread=false;loadInbox();}else io.execute(()->{try{SmsStore.markAllRead(this);}catch(RuntimeException ignored){}main.post(()->{if(inboxCache!=null)for(SmsStore.ThreadRow r:inboxCache)r.unread=false;invalidateInbox();renderCached(true);});});break;
                case 1: if(demo)warn("Contact access is not used in sample mode.");else if(checkSelfPermission(Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED)warn("Contact names are enabled.");else requestPermissions(new String[]{Manifest.permission.READ_CONTACTS},ASK_CONTACTS);break;
                case 2: startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));break;
                case 3: startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));break;
                case 4: demo=false;showSetup();break;
            }
        }).show();
    }
    private void openThread(long id,String addr,String display){
        thread=id;address=addr;name=display;screen="chat";LinearLayout page=base();if(demo)banner(page,"Sample conversation · simulated SMS");
        header(page,name,address,true,this::threadMenu);line(page);chatScroll=new ScrollView(this);chatScroll.setFillViewport(true);page.addView(chatScroll,new LinearLayout.LayoutParams(-1,0,1));chat=col();chat.setPadding(dp(14),dp(14),dp(14),dp(14));chat.setGravity(Gravity.BOTTOM);chatScroll.addView(chat,new ScrollView.LayoutParams(-1,-2));composer(page,"");
        if(demo){ArrayList<SmsStore.Msg> ms=demoMessages.get(thread);if(ms!=null)for(SmsStore.Msg m:ms)m.unread=false;}
        else{boolean wasUnread=hasUnread(id);cachedRead(id,true);Alerts.cancel(this,address);if(wasUnread)io.execute(()->{try{SmsStore.read(this,id,true);}catch(RuntimeException ignored){}main.post(this::invalidateInbox);});}
        loadChat(true);
    }
    private void loadChat(boolean forceBottom){
        if(!"chat".equals(screen)||chat==null)return;int ticket=++chatRequest;long id=thread;
        if(demo){renderChat(demoMessages.getOrDefault(id,new ArrayList<>()),forceBottom);return;}
        io.execute(()->{try{List<SmsStore.Msg> data=SmsStore.thread(this,id);main.post(()->{if(ticket==chatRequest&&"chat".equals(screen)&&thread==id)renderChat(data,forceBottom);});}catch(RuntimeException ex){main.post(()->{if(ticket==chatRequest&&"chat".equals(screen)){chat.removeAllViews();chat.addView(empty("Couldn't load this conversation."));}});}});
    }
    private void renderChat(List<SmsStore.Msg> messages,boolean forceBottom){
        boolean bottom=forceBottom||chatScroll.getChildCount()==0||chatScroll.getScrollY()+chatScroll.getHeight()>=chat.getHeight()-dp(120);
        chat.removeAllViews();if(messages.isEmpty()){chat.addView(empty("Start a conversation"));return;}
        LocalDate prev=null;
        for(SmsStore.Msg m:messages){
            LocalDate day=Instant.ofEpochMilli(m.date).atZone(ZoneId.systemDefault()).toLocalDate();
            if(!day.equals(prev)){TextView dt=text(fullDate(m.date),12,MUTED,false);dt.setGravity(Gravity.CENTER);chat.addView(dt,new LinearLayout.LayoutParams(-1,-2));space(chat,12);prev=day;}
            boolean out=!m.incoming();TextView bubble=text(m.body,15,out?WHITE:INK,false);bubble.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*.80f));bubble.setPadding(dp(15),dp(11),dp(15),dp(11));bubble.setBackground(fill(out?0xff252525:0xffeeeeee,0,17));bubble.setTextIsSelectable(true);
            LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.gravity=out?Gravity.END:Gravity.START;chat.addView(bubble,bp);
            TextView stamp=text(shortDate(m.date)+(out&&!m.state().isEmpty()?" · "+m.state():""),11,MUTED,false);LinearLayout.LayoutParams st=new LinearLayout.LayoutParams(-2,-2);st.gravity=out?Gravity.END:Gravity.START;st.setMargins(dp(5),dp(3),dp(5),dp(11));chat.addView(stamp,st);
        }
        if(bottom)chatScroll.post(()->chatScroll.fullScroll(View.FOCUS_DOWN));
    }
    private void composer(LinearLayout page,String initial){
        line(page);LinearLayout c=row();c.setGravity(Gravity.BOTTOM);c.setPadding(dp(14),dp(9),dp(14),dp(12));
        ImageButton attachment=icon(R.drawable.ic_plus,"Attachments",()->warn("This is an SMS-only test version. MMS picture and group messages are not supported."));addIcon(c,attachment);
        input=new EditText(this);input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);input.setTextSize(15);input.setMinLines(1);input.setMaxLines(4);input.setHint("Text message");input.setText(initial);input.setPadding(dp(15),dp(12),dp(15),dp(12));input.setBackground(fill(0xffeeeeee,0,24));
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(0,-2,1);ip.setMargins(dp(6),0,dp(8),0);c.addView(input,ip);
        sendButton=icon(R.drawable.ic_send,"Send SMS",this::send);sendButton.setBackground(fill(INK,0,24));sendButton.setImageTintList(android.content.res.ColorStateList.valueOf(WHITE));addIcon(c,sendButton);page.addView(c);
        input.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int count,int after){}public void onTextChanged(CharSequence s,int st,int before,int count){updateSend();}public void afterTextChanged(Editable e){}});updateSend();
    }
    private void updateSend(){if(sendButton==null||input==null)return;boolean dest="compose".equals(screen)?recipient!=null&&!recipient.getText().toString().trim().isEmpty():address!=null&&!address.isEmpty();boolean enabled=dest&&!input.getText().toString().trim().isEmpty();sendButton.setEnabled(enabled);sendButton.setAlpha(enabled?1:.35f);}
    private void showCompose(String to,String body){
        screen="compose";thread=-1;address=to;LinearLayout page=base();if(demo)banner(page,"Sample conversation · no real SMS");
        header(page,"New message",null,true,null);line(page);
        LinearLayout r=row();r.setPadding(dp(20),dp(9),dp(13),dp(9));r.addView(text("To",15,MUTED,false));recipient=new EditText(this);recipient.setSingleLine();recipient.setHint("Phone number");recipient.setText(to);recipient.setTextSize(16);recipient.setInputType(android.text.InputType.TYPE_CLASS_PHONE);recipient.setBackgroundColor(android.graphics.Color.TRANSPARENT);recipient.setPadding(dp(12),dp(8),dp(8),dp(8));weight(r,recipient);addIcon(r,icon(R.drawable.ic_plus,"Choose contact",()->{if(demo){new AlertDialog.Builder(this).setItems(new String[]{"Alex Chen","Sam Taylor"},(d,w)->recipient.setText(w==0?"0400000101":"0400000102")).show();return;}Intent pick=new Intent(Intent.ACTION_PICK,ContactsContract.CommonDataKinds.Phone.CONTENT_URI);try{startActivityForResult(pick,PICK_CONTACT);}catch(ActivityNotFoundException ex){warn("No contacts picker available. Enter the number.");}}));page.addView(r);line(page);
        TextView detail=empty(demo?"Enter a sample recipient and message.":"Enter a number to send a standard SMS using your default SMS SIM.");page.addView(detail,new LinearLayout.LayoutParams(-1,0,1));composer(page,body);
        recipient.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int count,int after){}public void onTextChanged(CharSequence s,int st,int before,int count){updateSend();}public void afterTextChanged(Editable e){}});
    }
    private void send(){
        if(input==null)return;String body=input.getText().toString();String to="compose".equals(screen)?recipient.getText().toString():address;
        if(body.trim().isEmpty())return;
        String validated=SmsLogic.recipient(to);
        if(validated==null){warn("This sender cannot receive a standard SMS. Enter a valid phone number.");return;}
        if(demo){long id=thread;if("compose".equals(screen)){id=-1;for(Map.Entry<Long,ArrayList<SmsStore.Msg>> e:demoMessages.entrySet())if(!e.getValue().isEmpty()&&validated.equals(e.getValue().get(0).address)){id=e.getKey();break;}if(id<0){id=demoNext++;demoMessages.put(id,new ArrayList<>());demoNames.put(id,validated);}}demoMessages.get(id).add(new SmsStore.Msg(System.nanoTime(),id,validated,body,System.currentTimeMillis(),2,false,0));openThread(id,validated,demoNames.getOrDefault(id,validated));return;}
        if(!SmsStore.canSend(this)){warn("Messages needs the default SMS role and Send SMS permission.");return;}
        final boolean creating="compose".equals(screen);final long current=thread;final String display=name;
        sendButton.setEnabled(false);
        io.execute(()->{String error=SmsSender.send(this,validated,body);long id=current;String n=display;if(error==null&&creating)try{id=SmsStore.threadId(this,validated);n=SmsStore.contact(this,validated);}catch(RuntimeException ignored){}
            final long sentThread=id;final String sentName=n;
            main.post(()->{if(isFinishing())return;if(error!=null){warn(error);updateSend();return;}
                invalidateInbox();if(creating&&"compose".equals(screen)){hideKeyboard();if(sentThread>=0)openThread(sentThread,validated,sentName);else showInbox();}
                else if("chat".equals(screen)&&thread==current){input.setText("");loadChat(true);}
            });});
    }
    private void threadMenu(){new AlertDialog.Builder(this).setItems(new String[]{"Mark as unread","Delete conversation"},(d,w)->{
        final long id=thread;if(w==0){if(demo){for(SmsStore.Msg m:demoMessages.getOrDefault(id,new ArrayList<>()))if(m.incoming())m.unread=true;back();}else io.execute(()->{try{SmsStore.read(this,id,false);main.post(()->{cachedRead(id,false);invalidateInbox();back();});}catch(RuntimeException e){main.post(()->warn("Could not mark conversation unread."));}});}
        else new AlertDialog.Builder(this).setTitle("Delete conversation?").setMessage(demo?"Delete the sample messages?":"This permanently removes the SMS messages in this conversation from Android’s SMS database.").setNegativeButton("Cancel",null).setPositiveButton("Delete",(dlg,which)->{if(demo){demoMessages.remove(id);demoNames.remove(id);back();}else io.execute(()->{try{SmsStore.remove(this,id);main.post(()->{if(inboxCache!=null)inboxCache.removeIf(r->r.id==id);invalidateInbox();back();});}catch(RuntimeException e){main.post(()->warn("Couldn't delete conversation."));}});}).show();
    }).show();}
    private void back(){hideKeyboard();if("chat".equals(screen)||"compose".equals(screen)){showInbox();}else if(demo){demo=false;if(realReady())showInbox();else showSetup();}else super.onBackPressed();}
    @Override public void onBackPressed(){back();}
    private void handleIntent(Intent i){if(i==null||!realReady())return;String addr=i.getStringExtra("openAddress");
        if(addr!=null&&!addr.isEmpty()){i.removeExtra("openAddress");io.execute(()->{try{long id=SmsStore.threadId(this,addr);String n=SmsStore.contact(this,addr);main.post(()->openThread(id,addr,n));}catch(RuntimeException ignored){}});return;}
        if(Intent.ACTION_SENDTO.equals(i.getAction())&&i.getData()!=null){Uri u=i.getData();String a=u.getSchemeSpecificPart();if(a==null)a="";int index=a.indexOf('?');if(index>=0)a=a.substring(0,index);String body=i.getStringExtra("sms_body");if(body==null)body=i.getStringExtra(Intent.EXTRA_TEXT);if(body==null)body="";i.setAction(Intent.ACTION_MAIN);showCompose(a,body);}
    }
    private void seedDemo(){
        addDemo(1,"Alex Chen","0400000101",new String[]{"Are we still on for tomorrow?","Yep, I'll see you there around ten.","Perfect. See you tomorrow!"},true);
        addDemo(2,"Sam Taylor","0400000102",new String[]{"Thanks for sending that through."},true);
        addDemo(3,"Delivery updates","Service sender",new String[]{"Your parcel has been delivered."},false);
        addDemo(4,"Jamie Lee","0400000104",new String[]{"How did the weekend go?","Really good, thanks!"},false);
        addDemo(5,"Dental clinic","0400000105",new String[]{"Reminder: Your appointment is on Tuesday."},false);
        addDemo(6,"Morgan Park","0400000106",new String[]{"Let me know when you're free."},false);
    }
    private void addDemo(long id,String n,String a,String[] bodies,boolean unread){demoNames.put(id,n);ArrayList<SmsStore.Msg> msgs=new ArrayList<>();for(int j=0;j<bodies.length;j++)msgs.add(new SmsStore.Msg(id*10+j,id,a,bodies[j],System.currentTimeMillis()-id*3600000+(j*60000),j%2==0?1:2,unread&&j==bodies.length-1,0));demoMessages.put(id,msgs);}
    private List<SmsStore.ThreadRow> demoInbox(String q,boolean onlyUnread){
        q=q.toLowerCase(Locale.ROOT);ArrayList<SmsStore.ThreadRow> rows=new ArrayList<>();for(Map.Entry<Long,ArrayList<SmsStore.Msg>> e:demoMessages.entrySet()){ArrayList<SmsStore.Msg> m=e.getValue();if(m.isEmpty())continue;SmsStore.ThreadRow r=new SmsStore.ThreadRow(m.get(m.size()-1),demoNames.getOrDefault(e.getKey(),"Sample number"));for(SmsStore.Msg s:m)r.unread|=s.unread;boolean match=r.name.toLowerCase(Locale.ROOT).contains(q)||r.address.contains(q);for(SmsStore.Msg s:m)match|=s.body.toLowerCase(Locale.ROOT).contains(q);if(match&&(!onlyUnread||r.unread))rows.add(r);}rows.sort((x,y)->Long.compare(y.date,x.date));return rows;
    }
}
