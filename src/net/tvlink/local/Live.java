package net.tvlink.local;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.KeyEvent;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.util.*;

/** Non-exported, opt-in local remote. Never restarted or launched on boot. */
public final class Live extends Service implements LocalLink.Listener {
    static Live current;
    static String message="";
    static boolean approved;
    private final Handler main=new Handler();
    private Diagnostics d;
    private final LinkedList<String> activity=new LinkedList<String>();
    private volatile String log="",report="";
    volatile LocalLink.Frame frame;
    int frameId,viewId=1;
    private static final class Launchers {
        final ArrayList<Intent> intents=new ArrayList<Intent>();
        final ArrayList<String> names=new ArrayList<String>();
    }
    private volatile Launchers catalog=new Launchers();
    private final java.text.SimpleDateFormat eventClock=new java.text.SimpleDateFormat("HH:mm:ss",Locale.US);
    private String lastMedia="",lastCheck="";
    private long deadline,remind;
    private int network;
    private boolean registered;
    LocalLink link;
    private final BroadcastReceiver off=new BroadcastReceiver(){
        public void onReceive(Context c,Intent i){end("Screen turned off.");}
    };
    public IBinder onBind(Intent intent){return null;}
    public int onStartCommand(Intent i,int flags,int id){
        if(i==null || !"START".equals(i.getAction())){
            if(current==this)end("Control stopped.");else stopSelf();
            return START_NOT_STICKY;
        }
        if(current!=null)return START_NOT_STICKY;
        if(!approved || !Home.visible){stopSelf();return START_NOT_STICKY;}
        approved=false;
        current=this;
        message="";
        d=Diagnostics.get(this);
        network=d.network();
        deadline=SystemClock.elapsedRealtime()+300000;
        try{
            notifyUser("Waiting for one laptop");
            registerReceiver(off,new IntentFilter(Intent.ACTION_SCREEN_OFF));registered=true;
            if(network!=ConnectivityManager.TYPE_WIFI && network!=ConnectivityManager.TYPE_ETHERNET){end("Connect to Wi-Fi or Ethernet to pair.");return START_NOT_STICKY;}
            prepare();
        }catch(Exception e){end("Cannot start. Check Wi-Fi and notification support.");}
        return START_NOT_STICKY;
    }
    private void notifyUser(String detail)throws Exception{
        Intent stop=new Intent(this,Live.class).setAction("STOP");
        PendingIntent pi=PendingIntent.getService(this,1,stop,PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT>=23?0x04000000:0));
        Notification.Builder b=new Notification.Builder(this);
        if(Build.VERSION.SDK_INT>=26){
            Class<?> channel=Class.forName("android.app.NotificationChannel");
            Object obj=channel.getConstructor(String.class,CharSequence.class,int.class).newInstance("live","TV remote",2);
            NotificationManager.class.getMethod("createNotificationChannel",channel).invoke(getSystemService(NOTIFICATION_SERVICE),obj);
            Notification.Builder.class.getMethod("setChannelId",String.class).invoke(b,"live");
        }
        startForeground(883,b.setSmallIcon(getApplicationInfo().icon).setOngoing(true)
          .setContentTitle("TV Link · Select to disconnect").setContentText(detail).setContentIntent(pi).build());
    }
    private static InterfaceAddress route(int network)throws Exception{
        InterfaceAddress route=null;
        boolean wifi=network==ConnectivityManager.TYPE_WIFI;
        for(NetworkInterface face:Collections.list(NetworkInterface.getNetworkInterfaces())){
            String name=face.getName();
            if(face.isLoopback() || !face.isUp() || face.isPointToPoint() || face.isVirtual() || name.startsWith("p2p") || name.startsWith("rmnet"))continue;
            for(InterfaceAddress addr:face.getInterfaceAddresses()){
                if(addr.getAddress() instanceof Inet4Address && addr.getAddress().isSiteLocalAddress()){
                    if(wifi&&name.startsWith("wlan") || !wifi&&name.startsWith("eth"))return addr;
                    if(route==null)route=addr;
                }
            }
        }
        if(route==null)throw new IOException("No private address");
        return route;
    }
    private int epoch;
    private void prepare(){
        final int attempt=++epoch;
        new Thread(new Runnable(){public void run(){
            try{
                final InterfaceAddress r=route(network);
                final Launchers list=findLaunchers();
                final LocalLink candidate=new LocalLink((Inet4Address)r.getAddress(),r.getNetworkPrefixLength(),8844,Live.this);
                main.post(new Runnable(){public void run(){
                    if(attempt!=epoch||current!=Live.this||!Home.visible){candidate.stop();return;}
                    catalog=list;link=candidate;
                    report=d.details();
                    if(Home.front!=null)Home.front.wake();
                    new Thread(candidate,"TV Link").start();
                    main.post(tick);
                }});
            }catch(Exception e){main.post(new Runnable(){public void run(){
                if(current==Live.this&&attempt==epoch)end("Pairing unavailable. Check private Wi-Fi.");
            }});}
        }},"TV network setup").start();
    }
    private final Runnable tick=new Runnable(){public void run(){
        if(current!=Live.this || link==null)return;
        long now=SystemClock.elapsedRealtime();
        if(now>=deadline || !link.active()){end("Session closed. Start pairing to reconnect.");return;}
        if(d.network()!=network){end("Network changed. Pair again.");return;}
        if(!Home.visible && !link.paired()){end("Pairing stopped.");return;}
        String media=d.media;
        if(!lastMedia.equals(media)){if(!lastMedia.isEmpty())event(media);lastMedia=media;}
        if(!lastCheck.equals(d.result)){if(!lastCheck.isEmpty())event("YouTube · "+d.result);lastCheck=d.result;}
        report=d.details();
        if(link.paired() && !Home.visible && now>=remind){
            toast("TV Link active · Open TV Link and press Back to stop");remind=now+60000;
        }
        main.postDelayed(this,1000);
    }};
    private void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
    void event(String text){
        if(link==null||!link.paired())return;
        String stamp=eventClock.format(new Date());
        activity.addFirst(stamp+"   "+text);
        if(activity.size()>10)activity.removeLast();
        StringBuilder b=new StringBuilder();
        for(String e:activity)b.append(e).append('\n');
        log=b.toString();
    }
    String summary(){return report;}
    public String info(){return report;}
    public String events(){return log;}
    public LocalLink.Frame preview(){return frame;}
    public String[] apps(){return catalog.names.toArray(new String[0]);}
    private Launchers findLaunchers(){
        Launchers list=new Launchers();
        PackageManager pm=getPackageManager();
        HashSet<String> seen=new HashSet<String>();
        seen.add(getPackageName());
        for(String category:new String[]{"android.intent.category.LEANBACK_LAUNCHER",Intent.CATEGORY_LAUNCHER}){
            Intent base=new Intent(Intent.ACTION_MAIN).addCategory(category);
            try{
                List<ResolveInfo> items=pm.queryIntentActivities(base,0);
                Collections.sort(items,new ResolveInfo.DisplayNameComparator(pm));
                for(ResolveInfo r:items){
                    ActivityInfo a=r.activityInfo;
                    if(a==null||!a.exported||!a.enabled||!seen.add(a.packageName)||list.names.size()>=100)continue;
                    String label=r.loadLabel(pm).toString().replaceAll("[\\p{Cntrl}]"," ").trim();
                    list.names.add(label.substring(0,Math.min(55,label.length())));
                    list.intents.add(new Intent(base).setClassName(a.packageName,a.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
            }catch(RuntimeException ignored){}
        }
        return list;
    }
    private boolean valid(LocalLink source){
        return current==this && source==link && source.active() && source.paired() &&
            SystemClock.elapsedRealtime()<deadline && network==d.network();
    }
    public void launch(final LocalLink source,final int index){main.post(new Runnable(){public void run(){
        if(!valid(source)||index<0||index>=catalog.intents.size())return;
        try{startActivity(catalog.intents.get(index));event("Open app · "+catalog.names.get(index));}
        catch(RuntimeException unsupported){event("This app could not open");}
    }});}
    public void point(final LocalLink source,final int x,final int y,final int view,final boolean click){
        main.post(new Runnable(){public void run(){
            if(current!=Live.this || source!=link || frame==null || view!=viewId ||
               Home.front==null || !source.needsPreview() || (click&&!valid(source)))return;
            Home.front.pointer(x,y,click);
        }});
    }
    public void paired(final LocalLink source){main.post(new Runnable(){public void run(){
        if(current!=Live.this||source!=link || !link.active())return;
        try{notifyUser("Laptop connected · Controls and live diagnostics enabled");}
        catch(Exception e){end("Unable to show control notification.");return;}
        if(Home.front!=null)Home.front.wake();
        event("Laptop connected");toast("TV Link · Laptop connected");
        remind=SystemClock.elapsedRealtime()+60000;
    }});}
    public void ended(final LocalLink source,final String why){main.post(new Runnable(){public void run(){
        if(current==Live.this&&source==link)end(why);
    }});}
    public void choose(final LocalLink source,final LocalLink.Action action){main.post(new Runnable(){public void run(){
        if(current!=Live.this || source!=link || !link.paired())return;
        if(action==LocalLink.Action.END){end("Laptop disconnected.");return;}
        if(!link.active() || SystemClock.elapsedRealtime()>=deadline || d.network()!=network){end("Connection expired.");return;}
        event("Laptop · "+action.label);
        try{
            switch(action){
              case TEST:d.test();if(Home.front!=null)Home.front.wake();return;
              case UP:case DOWN:
                d.sound.adjustStreamVolume(AudioManager.STREAM_MUSIC,action==LocalLink.Action.UP?AudioManager.ADJUST_RAISE:AudioManager.ADJUST_LOWER,AudioManager.FLAG_SHOW_UI);
                d.refresh();return;
              case PLAY:media(KeyEvent.KEYCODE_MEDIA_PLAY);return;
              case PAUSE:media(KeyEvent.KEYCODE_MEDIA_PAUSE);return;
              case NEXT:media(KeyEvent.KEYCODE_MEDIA_NEXT);return;
              case PREV:media(KeyEvent.KEYCODE_MEDIA_PREVIOUS);return;
              default:if(!open(Live.this,d,action))event("Screen unavailable on this TV");
            }
        }catch(RuntimeException unsupported){event("Control unavailable on this TV");}
    }});}
    private void media(int button){
        long when=SystemClock.uptimeMillis();
        d.sound.dispatchMediaKeyEvent(new KeyEvent(when,when,KeyEvent.ACTION_DOWN,button,0));
        d.sound.dispatchMediaKeyEvent(new KeyEvent(when,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,button,0));
        d.refresh();event("Media request sent to Android");
    }
    static boolean open(Context c,Diagnostics d,LocalLink.Action a){
        Intent i=null;
        try{
            switch(a){
              case DETAILS:i=d.pkg==null?new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS):
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+d.pkg));break;
              case WATCH:
                String player=d.pkg;
                if(player==null)return false;
                PackageManager pm=c.getPackageManager();
                i=pm.getLaunchIntentForPackage(player);
                // Some TV players expose only a Leanback launcher. KitKat has no helper for it.
                if(i==null){
                    Intent tv=new Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.LEANBACK_LAUNCHER").setPackage(player);
                    for(ResolveInfo entry:pm.queryIntentActivities(tv,0)){
                        ActivityInfo activity=entry.activityInfo;
                        if(activity!=null && activity.exported && activity.enabled && player.equals(activity.packageName)){
                            i=tv.setClassName(player,activity.name);break;
                        }
                    }
                }
                break;
              case WIFI:i=new Intent(Settings.ACTION_WIFI_SETTINGS);break;
              case CLOCK:i=new Intent(Settings.ACTION_DATE_SETTINGS);break;
              case WEB:
                i=new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.youtube.com/"));
                Intent browser=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER);
                ResolveInfo r=c.getPackageManager().resolveActivity(browser,PackageManager.MATCH_DEFAULT_ONLY);
                if(r!=null && r.activityInfo!=null && !"android".equals(r.activityInfo.packageName))i.setPackage(r.activityInfo.packageName);
                break;
              case HOME:i=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);break;
              case RETURN:i=new Intent(c,Home.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);break;
              default:return false;
            }
            if(i!=null){c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return true;}
        }catch(RuntimeException unavailable){}
        return false;
    }
    void end(String reason){
        if(current!=this)return;
        boolean paired=link!=null&&link.paired();
        current=null;approved=false;epoch++;message=reason;
        if(link!=null)link.stop();
        link=null;activity.clear();frame=null;log="";report="";lastCheck="";lastMedia="";
        catalog=new Launchers();
        if(Home.front!=null){Home.front.clearPreview();Home.front.wake();}
        main.removeCallbacks(tick);
        if(registered){unregisterReceiver(off);registered=false;}
        stopForeground(true);stopSelf();
        if(paired)toast("TV Link · Disconnected");
    }
    public void onDestroy(){if(current==this)end("Session stopped.");super.onDestroy();}
}
