package net.tvlink.local;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.nio.charset.StandardCharsets;

/** Exercise the exact HTTP component shipped in the APK on a private test interface. */
public class LocalLinkTest implements LocalLink.Listener {
    int changes;
    LocalLink.Action pick;
    String end;
    public String info(){return "Android 4.4.4\nApp <example>\nClock";}
    public void paired(LocalLink l){changes++;}
    public void choose(LocalLink l,LocalLink.Action a){pick=a;}
    public void ended(LocalLink l,String reason){end=reason;}
    static void check(boolean condition){if(!condition)throw new AssertionError();}
    static String request(LocalLink l,String data,int status) throws Exception{
        HttpURLConnection con=(HttpURLConnection)new URL(l.url()+"/").openConnection(Proxy.NO_PROXY);
        con.setConnectTimeout(2500);con.setReadTimeout(3500);
        if(data!=null){
            con.setDoOutput(true);
            con.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
            try(OutputStream out=con.getOutputStream()){out.write(data.getBytes(StandardCharsets.UTF_8));}
        }
        if(con.getResponseCode()!=status) throw new AssertionError("status "+con.getResponseCode()+" wanted "+status);
        check(con.getHeaderField("Cache-Control").equals("no-store"));
        String result;
        try(InputStream in=status<400?con.getInputStream():con.getErrorStream()){
            result=new String(in.readAllBytes(),StandardCharsets.UTF_8);
        }finally{con.disconnect();}
        return result;
    }
    static String postPair(LocalLink l)throws Exception{
        String form=request(l,null,200);
        check(form.contains("Pairing code")&&!form.contains("Android 4.4.4")&&!form.contains(l.code()));
        String page=request(l,"code="+l.code(),200);
        check(page.contains("Android 4.4.4") && page.contains("&lt;example&gt;") && l.code().isEmpty());
        Matcher m=Pattern.compile("name=ticket value='([a-f0-9]+)'").matcher(page);
        check(m.find());return "ticket="+m.group(1)+"&pick=";
    }
    public static void main(String[] args)throws Exception{
        Inet4Address host=(Inet4Address)InetAddress.getByName(args[0]);
        check(host.isSiteLocalAddress());
        check(LocalLink.sameSubnet(host,host,24));
        check(!LocalLink.sameSubnet(host,InetAddress.getByName("127.0.0.1"),24));
        for(LocalLink.Action a:LocalLink.Action.values()){
            LocalLinkTest c=new LocalLinkTest();
            LocalLink l=new LocalLink(host,24,0,c);
            Thread t=new Thread(l);t.setDaemon(true);t.start();
            try{
                check(l.seconds()>0 && l.seconds()<=300);
                request(l,"code=00000000",403);
                String prefix=postPair(l);
                check(c.changes==1);
                check(!request(l,null,200).contains("Android 4.4.4"));
                request(l,"ticket=wrong&pick=DETAILS",403);
                request(l,prefix+"UNKNOWN",400);
                check(request(l,prefix+"REFRESH",200).contains("Connected"));
                check(c.pick==null);
                check(request(l,prefix+a,200).contains("Session ended"));
                t.join(2000);
                check(!t.isAlive() && c.pick==a);
                System.out.println("PASS paired, refreshed, dispatched "+a+" and stopped");
            }finally{l.stop();}
        }
        LocalLinkTest c=new LocalLinkTest();
        LocalLink l=new LocalLink(host,24,0,c);
        Thread t=new Thread(l);t.setDaemon(true);t.start();
        try{
            for(int i=0;i<5;i++)request(l,"code=00000000",403);
            t.join(2000);check(!t.isAlive() && c.end.contains("incorrect") && c.changes==0);
            System.out.println("PASS five incorrect pairings close the session");
        }finally{l.stop();}
        LocalLink manual=new LocalLink(host,24,0,c);
        Thread tc=new Thread(manual);tc.setDaemon(true);tc.start();
        manual.stop();tc.join(2000);check(!tc.isAlive());
        System.out.println("PASS manual stop");
    }
}
