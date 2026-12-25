package net.tvlink.local;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import javax.net.ssl.*;

public final class Home extends Activity implements LocalLink.Listener {
    static final int BG=0xff061522, FG=0xfff8fbff, MINT=0xff6df4c7, SOFT=0xffb4cbe7, TILE=0xff153148;
    static final String[] PACKAGES={"com.liskovsoft.videomanager","com.liskovsoft.smartyoutubetv",
          "com.liskovsoft.videomanager.beta","com.liskovsoft.smarttubetv","com.google.android.youtube.tv","com.google.android.youtube"};
    final Handler ui=new Handler();
    TextView data,title,number,note,timer;
    Button start;
    LocalLink link;
    volatile int generation;
    boolean starting;
    String pkg,appName,version;
    volatile String netTest="Not tested";
    boolean visible;
    float unit;
    private int px(float n){return Math.round(n*unit);}
    private TextView text(LinearLayout box,String label,float size,int color,boolean bold) {
        TextView v=new TextView(this);
        v.setText(label);v.setTextColor(color);v.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        v.setTypeface(Typeface.SANS_SERIF,bold?Typeface.BOLD:Typeface.NORMAL);
        v.setPadding(0,px(3),0,px(3));box.addView(v);return v;
    }
    private GradientDrawable shape(int color){
        GradientDrawable s=new GradientDrawable();s.setColor(color);s.setCornerRadius(px(13));return s;
    }
    private Button button(LinearLayout box,String label,final String kind) {
        Button b=new Button(this); b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(22));b.setAllCaps(false);
        b.setTypeface(Typeface.SANS_SERIF,Typeface.BOLD);
        b.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);
        b.setPadding(px(19),0,px(13),0);
        int[][] states={{android.R.attr.state_pressed},{android.R.attr.state_focused},{}};
        int[] colors={0xffb2ffea,MINT,TILE};
        StateListDrawable list=new StateListDrawable();
        for(int i=0;i<states.length;i++)list.addState(states[i],shape(colors[i]));
        b.setBackground(list);b.setTextColor(new android.content.res.ColorStateList(states,new int[]{BG,BG,FG}));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,px(56));lp.bottomMargin=px(10);
        box.addView(b,lp);
        b.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            if(kind.equals("PAIR")){if(link!=null||starting)finishLink("Pairing stopped.");else begin();}
            else if(kind.equals("TEST")) testInternet();
            else open(LocalLink.Action.valueOf(kind));
        }});
        return b;
    }
    private void findApp() {
        pkg=null;version="";appName="YouTube app not found";
        PackageManager pm=getPackageManager();
        for(String name:PACKAGES)try{
            PackageInfo found=pm.getPackageInfo(name,0);
            appName=found.applicationInfo.loadLabel(pm).toString();
            version=found.versionName==null?"":found.versionName;
            pkg=name;return;
        }catch(PackageManager.NameNotFoundException missing){}
    }
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        android.util.DisplayMetrics m=getResources().getDisplayMetrics();
        unit=Math.min(m.widthPixels/1280f,m.heightPixels/720f);
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout outer=new LinearLayout(this);outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(px(67),px(35),px(67),px(32));scroll.addView(outer);
        text(outer,"TV Link",42,MINT,true);
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);row.setPadding(0,px(16),0,0);
        outer.addView(row);
        LinearLayout controls=new LinearLayout(this); controls.setOrientation(LinearLayout.VERTICAL);
        LinearLayout panel=new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
        row.addView(controls,new LinearLayout.LayoutParams(px(394),-2));row.addView(panel,new LinearLayout.LayoutParams(0,-2,1));
        panel.setPadding(px(54),0,0,0);
        start=button(controls,"Start pairing","PAIR");
        button(controls,"Test YouTube connection","TEST");
        button(controls,"YouTube app info","DETAILS");
        button(controls,"Open YouTube","WATCH");
        button(controls,"YouTube in browser","WEB");
        button(controls,"Date and time","CLOCK");
        button(controls,"Wi-Fi settings","WIFI");
        title=text(panel,"TV status",32,FG,true);
        number=text(panel,"",43,MINT,true);
        note=text(panel,"",23,SOFT,false);
        timer=text(panel,"",21,MINT,true);
        data=text(panel,"",23,FG,false);data.setLineSpacing(px(4),1);
        text(outer,"Use the arrows and OK. Back ends pairing.  ·  TV Link 1.0",19,SOFT,false);
        setContentView(scroll);
        start.requestFocus();
    }
    @Override protected void onResume(){
        super.onResume();visible=true;findApp();idle("");ui.post(tick);
    }
    @Override protected void onPause(){
        visible=false;ui.removeCallbacks(tick);finishLink("");super.onPause();
    }
    private void idle(String msg){
        start.setText("Start pairing");
        title.setText("TV status");number.setVisibility(View.GONE);timer.setVisibility(View.GONE);
        note.setText((msg.length()>0?msg+"\n":"")+"Start pairing on trusted Wi-Fi only. A laptop can read the status below and open the listed screens. This local link is unencrypted.");
        data.setText(info());
    }
    private void finishLink(String message){
        generation++;starting=false;
        LocalLink old=link;link=null;if(old!=null)old.stop();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(visible)idle(message);
    }
    private final Runnable tick=new Runnable(){public void run(){
        if(!visible)return;
        if(link!=null){
            int seconds=link.seconds();
            if(seconds<1)finishLink("Session expired.");
            else timer.setText(String.format(Locale.US,"Time left   %d:%02d",seconds/60,seconds%60));
        }
        data.setText(info());ui.postDelayed(this,1000);
    }};
    @Override public void onBackPressed(){if(link!=null||starting)finishLink("Pairing stopped.");else super.onBackPressed();}
    private void begin(){
        final int attempt=++generation;
        starting=true;start.setText("Cancel pairing");
        note.setText("Checking the local network…");
        new Thread(new Runnable(){public void run(){
            try{
                final LocalLink candidate=prepare();
                ui.post(new Runnable(){public void run(){
                    if(attempt!=generation || !visible){candidate.stop();return;}
                    link=candidate;starting=false;showPairing();
                }});
            }catch(final Exception error){
                ui.post(new Runnable(){public void run(){
                    if(attempt==generation && visible)finishLink("Pairing unavailable. Join private Wi-Fi and try again.");
                }});
            }
        }},"Local setup").start();
    }
    private LocalLink prepare() throws Exception {
            ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
            NetworkInfo n=cm.getActiveNetworkInfo();
            if(n==null || !n.isConnected() || (n.getType()!=ConnectivityManager.TYPE_WIFI && n.getType()!=ConnectivityManager.TYPE_ETHERNET)){
                throw new IOException("No Wi-Fi or Ethernet");
            }
            InterfaceAddress route=null;
            for(NetworkInterface face:Collections.list(NetworkInterface.getNetworkInterfaces())){
                String name=face.getName();
                if(face.isLoopback() || !face.isUp() || face.isPointToPoint() || face.isVirtual() || name.startsWith("p2p") || name.startsWith("rmnet"))continue;
                for(InterfaceAddress addr:face.getInterfaceAddresses()){
                    if(addr.getAddress() instanceof Inet4Address && addr.getAddress().isSiteLocalAddress()){
                        if(route==null || name.startsWith("wlan") || name.startsWith("eth"))route=addr;
                    }
                }
            }
            if(route==null)throw new IOException("No private address");
            return new LocalLink((Inet4Address)route.getAddress(),route.getNetworkPrefixLength(),8844,this);
    }
    private void showPairing(){
            title.setText(link.url());
            number.setText(link.code().substring(0,4)+"  "+link.code().substring(4));number.setVisibility(View.VISIBLE);
            note.setText("On the laptop, open the address above. Enter the eight digits without spaces. Keep this screen open.");
            timer.setText("Time left   5:00");timer.setVisibility(View.VISIBLE);
            start.setText("Stop pairing");getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            new Thread(link,"TV Link").start();
    }
    public void paired(final LocalLink current){ui.post(new Runnable(){public void run(){
        if(link!=current||!visible)return;
        title.setText("Laptop connected");number.setVisibility(View.GONE);
        note.setText("One browser can read this status and open the listed screens. Leave TV Link or press Back to disconnect.");
        start.setText("Disconnect");start.requestFocus();
    }});}
    public void choose(final LocalLink current, final LocalLink.Action action){
        ui.post(new Runnable(){public void run(){if(visible && current==link)open(action);}});
    }
    public void ended(final LocalLink current,final String why){
        ui.post(new Runnable(){public void run(){if(current==link)finishLink(why);}});
    }
    public String info(){
        StringBuilder b=new StringBuilder();
        b.append("Android ").append(Build.VERSION.RELEASE).append("   ·   ").append(Build.CPU_ABI).append("\n");
        b.append(appName).append(" ").append(version).append("\n");
        try{
            StatFs disk=new StatFs(Environment.getDataDirectory().getAbsolutePath());
            b.append("Free storage   ").append(disk.getAvailableBytes()/1048576).append(" MB\n");
            ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();
            ((ActivityManager)getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(mem);
            b.append("Available RAM   ").append(mem.availMem/1048576).append(" MB").append(mem.lowMemory?"   ·   Low":"").append("\n");
        }catch(RuntimeException e){b.append("Memory details unavailable\n");}
        b.append("TV clock   ").append(new java.text.SimpleDateFormat("dd MMM yyyy, HH:mm",Locale.US).format(new Date())).append("\n");
        return b.append("YouTube HTTPS   ").append(netTest).toString();
    }
    private void open(LocalLink.Action a){
        finishLink("");
        if(a==LocalLink.Action.END){idle("Disconnected.");return;}
        Intent requested=null;
        switch(a){
            case DETAILS:
                requested=pkg==null?new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS):
                    new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+pkg));
                break;
            case WATCH: if(pkg!=null)requested=getPackageManager().getLaunchIntentForPackage(pkg);break;
            case WIFI: requested=new Intent(Settings.ACTION_WIFI_SETTINGS);break;
            case CLOCK: requested=new Intent(Settings.ACTION_DATE_SETTINGS);break;
            case WEB:
                requested=new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.youtube.com/"));
                Intent browser=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER);
                ResolveInfo r=getPackageManager().resolveActivity(browser,PackageManager.MATCH_DEFAULT_ONLY);
                if(r!=null && r.activityInfo!=null && !"android".equals(r.activityInfo.packageName))requested.setPackage(r.activityInfo.packageName);
                break;
            default: return;
        }
        if(requested!=null)try{startActivity(requested);return;}catch(RuntimeException unavailable){}
        idle("This screen is unavailable on this TV. Use the TV menu.");
    }
    private void testInternet(){
        if("Testing…".equals(netTest))return;
        netTest="Testing…";data.setText(info());
        new Thread(new Runnable(){ public void run(){
            HttpsURLConnection conn=null;
            try{
                conn=(HttpsURLConnection)new URL("https://www.youtube.com/generate_204").openConnection();
                conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(6000);conn.setReadTimeout(6000);conn.setUseCaches(false);
                int result=conn.getResponseCode();netTest=result==204?"Reachable":"HTTP "+result;
            }catch(SSLException e){netTest="TLS error. Check clock.";}
            catch(UnknownHostException e){netTest="DNS failed";}
            catch(SocketTimeoutException e){netTest="Timed out";}
            catch(Exception e){netTest="Unavailable";}
            finally{if(conn!=null)conn.disconnect();}
        }},"YouTube check").start();
    }
}
