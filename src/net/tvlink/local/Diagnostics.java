package net.tvlink.local;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;
import javax.net.ssl.*;

/** Samples device health without collecting network names, user content or app history. */
final class Diagnostics {
    private final Context app;
    final AudioManager sound;
    volatile String pkg, player="Checking YouTube…";
    private static final java.util.concurrent.ExecutorService samples=java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile boolean sampling,checking;
    private volatile String report="Checking TV status…";
    private volatile long nextSample;
    private volatile boolean low;
    private String disk="";
    private long readDiskAt;
    private String lastClock="";
    volatile String media="";
    private long clockMinute=-1;
    private final ActivityManager memory;
    private final ConnectivityManager connectivity;
    private final WifiManager radio;
    private final ActivityManager.MemoryInfo ram=new ActivityManager.MemoryInfo();
    volatile String result="Not tested";
    private volatile boolean running;
    private static Diagnostics instance;
    static Diagnostics get(Context c){
        if(instance==null)instance=new Diagnostics(c.getApplicationContext());
        return instance;
    }
    private Diagnostics(Context c){
        app=c;
        sound=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
        memory=(ActivityManager)app.getSystemService(Context.ACTIVITY_SERVICE);
        connectivity=(ConnectivityManager)app.getSystemService(Context.CONNECTIVITY_SERVICE);
        radio=(WifiManager)app.getSystemService(Context.WIFI_SERVICE);
    }
    void findApp(){
        if(checking)return;
        checking=true;
        samples.execute(new Runnable(){public void run(){
            try{lookup();}finally{checking=false;nextSample=0;}
        }});
    }
    private void lookup(){
        PackageManager pm=app.getPackageManager();
        String[] names={"com.liskovsoft.videomanager","com.liskovsoft.smartyoutubetv","com.liskovsoft.videomanager.beta",
          "com.liskovsoft.smarttubetv","com.google.android.youtube.tv","com.google.android.youtube"};
        for(String name:names)try{
            PackageInfo p=pm.getPackageInfo(name,0);
            String label=p.applicationInfo.loadLabel(pm).toString()+" "+(p.versionName==null?"":p.versionName);
            label=label.replaceAll("[\\p{Cntrl}]"," ").trim();
            player=label.substring(0,Math.min(label.length(),60));
            pkg=name;return;
        }catch(PackageManager.NameNotFoundException ignored){}catch(RuntimeException ignored){}
        player="YouTube app not found";pkg=null;
    }
    int network(){
        try{
            NetworkInfo n=connectivity.getActiveNetworkInfo();
            if(n!=null && n.isConnected())return n.getType();
        }catch(RuntimeException ignored){}
        return -1;
    }
    String wifi(){
        int type=network();
        if(type==ConnectivityManager.TYPE_ETHERNET)return "Ethernet";
        if(type!=ConnectivityManager.TYPE_WIFI)return "No Wi-Fi or Ethernet";
        try{
            WifiInfo w=radio.getConnectionInfo();
            if(w!=null && w.getRssi()>-127 && w.getRssi()<0){
                return "Wi-Fi   "+w.getRssi()+" dBm"+(w.getLinkSpeed()>0?"   ·   "+w.getLinkSpeed()+" Mbps link":"");
            }
        }catch(RuntimeException unsupported){}
        return "Wi-Fi connected";
    }
    String audio(){
        try{
            return "Media   "+sound.getStreamVolume(AudioManager.STREAM_MUSIC)+"/"+sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                +(sound.isMusicActive()?"   ·   Audio active":"   ·   Quiet");
        }catch(RuntimeException e){return "Media status unavailable";}
    }
    // The UI and service share one sampler. Slow firmware calls never queue up.
    String status(){
        long now=SystemClock.elapsedRealtime();
        if(!sampling && now>=nextSample){
            sampling=true;
            nextSample=now+(Live.current==null?5000:3000);
            samples.execute(new Runnable(){public void run(){
                try{report=sample();}
                catch(RuntimeException e){report="Some device details unavailable";}
                finally{sampling=false;}
            }});
        }
        return report;
    }
    boolean lowMemory(){return low;}
    void refresh(){nextSample=0;}
    private String sample(){
        long now=SystemClock.elapsedRealtime();
        StringBuilder b=new StringBuilder(320);
        b.append("Android ").append(Build.VERSION.RELEASE).append("   ·   ").append(Build.CPU_ABI).append("\n");
        b.append(player).append("\n");
        if(now>=readDiskAt){
            readDiskAt=now+30000;
            try{
                StatFs f=new StatFs(Environment.getDataDirectory().getAbsolutePath());
                disk="Free storage   "+f.getAvailableBytes()/1048576+" / "+f.getTotalBytes()/1048576+" MB";
            }catch(RuntimeException e){disk="Storage unavailable";}
        }
        b.append(disk).append('\n');
        try{
            memory.getMemoryInfo(ram);
            low=ram.lowMemory;
            b.append("Available RAM   ").append(ram.availMem/1048576).append(" / ").append(ram.totalMem/1048576).append(" MB").append(low?"   ·   Low":"").append("\n");
        }catch(RuntimeException e){b.append("Memory details unavailable\n");}
        media=audio();
        b.append(wifi()).append('\n').append(media).append('\n');
        long minute=System.currentTimeMillis()/60000;
        if(minute!=clockMinute){
            lastClock=new java.text.SimpleDateFormat("dd MMM yyyy, HH:mm",Locale.US).format(new Date());
            clockMinute=minute;
        }
        return b.append("TV clock   ").append(lastClock).toString();
    }
    String details(){return status()+"\nYouTube HTTPS   "+result;}
    boolean testing(){return running;}
    void test(){
        if(running)return;
        running=true;result="Testing…";
        new Thread(new Runnable(){public void run(){
            long began=SystemClock.elapsedRealtime();
            try{
                int code;
                boolean retry=false;
                try{code=fetch(false);}
                catch(SSLException old){
                    if(Build.VERSION.SDK_INT>=20)throw old;
                    retry=true;code=fetch(true);
                }
                result=code==204?(retry?"TLS 1.2 retry worked":"Reachable")+" · "+(SystemClock.elapsedRealtime()-began)+" ms":"HTTP "+code;
            }catch(SSLException e){result="TLS error. Check clock.";}
            catch(UnknownHostException e){result="DNS failed";}
            catch(SocketTimeoutException e){result="Timed out";}
            catch(Exception e){result="Unavailable";}
            finally{running=false;}
        }},"YouTube health check").start();
    }
    private static int fetch(boolean retry)throws IOException{
        HttpsURLConnection c=(HttpsURLConnection)new URL("https://www.youtube.com/generate_204").openConnection();
        try{
            if(retry)c.setSSLSocketFactory(new Tls12(c.getSSLSocketFactory()));
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(6000);c.setReadTimeout(6000);c.setUseCaches(false);
            return c.getResponseCode();
        }finally{c.disconnect();}
    }
    /** Use the platform's own trust manager, default hostname checks and ciphers. */
    static final class Tls12 extends SSLSocketFactory {
        final SSLSocketFactory base;
        Tls12(SSLSocketFactory base){this.base=base;}
        Socket enable(Socket socket){
            ((SSLSocket)socket).setEnabledProtocols(new String[]{"TLSv1.2"});
            return socket;
        }
        public String[] getDefaultCipherSuites(){return base.getDefaultCipherSuites();}
        public String[] getSupportedCipherSuites(){return base.getSupportedCipherSuites();}
        public Socket createSocket()throws IOException{return enable(base.createSocket());}
        public Socket createSocket(Socket s,String h,int p,boolean a)throws IOException{return enable(base.createSocket(s,h,p,a));}
        public Socket createSocket(String h,int p)throws IOException{return enable(base.createSocket(h,p));}
        public Socket createSocket(String h,int p,InetAddress b,int q)throws IOException{return enable(base.createSocket(h,p,b,q));}
        public Socket createSocket(InetAddress h,int p)throws IOException{return enable(base.createSocket(h,p));}
        public Socket createSocket(InetAddress h,int p,InetAddress b,int q)throws IOException{return enable(base.createSocket(h,p,b,q));}
    }
}
