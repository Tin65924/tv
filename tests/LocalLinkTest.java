package net.tvlink.local;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.nio.charset.StandardCharsets;

/** Exercise the exact HTTP component shipped in the APK on a private test interface. */
public class LocalLinkTest implements LocalLink.Listener {
    int changes;
    volatile LocalLink.Action pick;
    String end;
    public String info(){return "Android 4.4.4\nApp <example>\nClock";}
    public String events(){return "Last step · "+(pick==null?"Waiting":pick.name());}
    volatile LocalLink.Frame frame;
    volatile int launched=-1,px=-1,py=-1;
    volatile boolean clicked;
    public LocalLink.Frame preview(){return frame;}
    public String[] apps(){return new String[]{"Example <player>","App two"};}
    public void launch(LocalLink l,int i){launched=i;frame=null;}
    public void point(LocalLink l,int x,int y,int view,boolean click){check(view==3);px=x;py=y;clicked=click;}
    public void paired(LocalLink l){changes++;}
    public void choose(LocalLink l,LocalLink.Action a){pick=a;}
    public void ended(LocalLink l,String reason){end=reason;}
    static void check(boolean condition){if(!condition)throw new AssertionError();}
    static void checkUpdate(LocalLink l,String request,LocalLink.Frame expected,boolean sendFrame)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(l.url()+"/").openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(4000);c.setReadTimeout(5000);c.setDoOutput(true);
        c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
        try(OutputStream out=c.getOutputStream()){out.write(request.getBytes(StandardCharsets.UTF_8));}
        check(c.getResponseCode()==200);
        check("application/octet-stream".equals(c.getContentType()));
        int size=c.getHeaderFieldInt("X-Details",-1);
        check(c.getHeaderFieldInt("X-Image",-1)==(expected==null?0:expected.id));
        check(c.getHeaderFieldInt("X-View",-1)==(expected==null?0:expected.view));
        try(InputStream in=c.getInputStream()){
            byte[] bytes=in.readAllBytes();
            check(bytes.length==size+(sendFrame?expected.jpeg.length:0));
            check(new String(bytes,0,size,StandardCharsets.UTF_8).contains("Last step · "));
            if(sendFrame)check(Arrays.equals(expected.jpeg,Arrays.copyOfRange(bytes,size,bytes.length)));
        }finally{c.disconnect();}
    }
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
        check(page.contains("Example &lt;player&gt;")&&!page.contains("Example <player>"));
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
                check(request(l,prefix+"REFRESH",200).contains("Last step · Waiting"));
                check(c.pick==null);
                if(a!=LocalLink.Action.END){
                    check(request(l,prefix+a,200).contains("Requested "+a.label));
                    check(c.pick==a && l.active() && l.paired());
                    check(request(l,prefix+"REFRESH",200).contains("Last step · "+a.name()));
                    check(request(l,prefix+"NEXT",429).contains("Wait"));
                    check(c.pick==a);
                }
                check(request(l,prefix+"END",200).contains("Session ended"));
                t.join(2000);
                check(!t.isAlive() && c.pick==LocalLink.Action.END && !l.active());
                System.out.println("PASS "+a+" with live status, authorization and stop");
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
        LocalLink preview=new LocalLink(host,24,0,c);
        Thread tp=new Thread(preview);tp.setDaemon(true);tp.start();
        try{
            String prefix=postPair(preview);
            request(preview,prefix+"CLICK222,555,3",409);
            check(c.px==-1);
            byte[] sample=new byte[20480];
            new java.util.Random(53).nextBytes(sample);
            c.frame=new LocalLink.Frame(1,3,sample);
            checkUpdate(preview,prefix+"REFRESH0",c.frame,true);
            for(int n=0;n<5;n++)checkUpdate(preview,prefix+"REFRESH1",c.frame,false);
            checkUpdate(preview,prefix+"QUIET",null,false);
            check(!preview.needsPreview());
            request(preview,prefix+"CLICK222,555,3",409);
            checkUpdate(preview,prefix+"REFRESH0",c.frame,true);
            check(preview.needsPreview());
            request(preview,prefix+"CLICK222,555,2",409);
            c.frame=new LocalLink.Frame(2,3,sample);
            checkUpdate(preview,prefix+"REFRESH1",c.frame,true);
            System.out.println("PASS one 20 KiB JPEG, five delta polls with zero JPEG bytes, hidden, resume and changed image");
            request(preview,prefix+"MOVE1000,12,3",409);
            request(preview,prefix+"MOVE222,555,3",200);
            check(c.px==222&&c.py==555&&!c.clicked);
            request(preview,prefix+"CLICK420,33,3",200);
            check(c.px==420&&c.py==33&&c.clicked);
            request(preview,prefix+"APP2",400);
            check(c.launched==-1);
            Thread.sleep(600);
            request(preview,prefix+"APP1",200);
            check(c.launched==1 && c.frame==null);
            request(preview,prefix+"CLICK0,0,3",409);
            check(c.px==420 && c.py==33);
            checkUpdate(preview,prefix+"REFRESH2",null,false);
            System.out.println("PASS cursor, click, background rejection and app list limits");
        }finally{preview.stop();}
        LocalLink pending=new LocalLink(host,24,0,c);
        Thread sock=new Thread(pending);sock.setDaemon(true);sock.start();
        try(Socket partial=new Socket(host,new URL(pending.url()).getPort())){
            partial.setSoTimeout(1500);
            partial.getOutputStream().write("GET / HTTP".getBytes(StandardCharsets.US_ASCII));
            Thread.sleep(100);
            pending.stop();sock.join(1200);check(!sock.isAlive());
            System.out.println("PASS stop closes a pending request");
        }finally{pending.stop();}
        LocalLink timeout=new LocalLink(host,24,0,c);
        Thread td=new Thread(timeout);td.setDaemon(true);td.start();
        try{
            postPair(timeout);
            td.join(39500);
            check(!td.isAlive() && c.end.contains("Laptop disconnected") && !timeout.active());
            System.out.println("PASS idle browser disconnect");
        }finally{timeout.stop();}
    }
}
