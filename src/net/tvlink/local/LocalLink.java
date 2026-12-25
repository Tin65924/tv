package net.tvlink.local;

import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.concurrent.TimeUnit;

/** A single temporary, user-initiated connection. No general purpose command interface. */
public final class LocalLink implements Runnable {
    public enum Action {
        TEST("Test YouTube"), RETURN("TV Link"), PLAY("Play"), PAUSE("Pause"),
        PREV("Previous"), NEXT("Next"), DOWN("Volume −"), UP("Volume +"),
        DETAILS("YouTube app info"), WATCH("Open YouTube"), CLOCK("Date and time"),
        WIFI("Wi-Fi settings"), WEB("YouTube in browser"), HOME("TV home"), END("Disconnect");
        final String label;
        Action(String label) { this.label=label; }
    }
    // Published once by the encoder. The HTTP thread streams the JPEG without a Base64 copy.
    public static final class Frame {
        final int id,view;
        final byte[] jpeg;
        Frame(int id,int view,byte[] jpeg){this.id=id;this.view=view;this.jpeg=jpeg;}
    }
    private static final Pattern POINT=Pattern.compile("(MOVE|CLICK)[0-9]{1,4},[0-9]{1,4},[0-9]{1,9}");
    private static final Pattern APP=Pattern.compile("APP[0-9]{1,3}");
    private static final Pattern POLL=Pattern.compile("REFRESH[0-9]{0,9}");
    private static final Pattern SIZE=Pattern.compile("[0-9]{1,3}");
    private static final Action[] ACTIONS=Action.values();
    public interface Listener {
        String info();
        String events();
        Frame preview();
        String[] apps();
        void launch(LocalLink link,int index);
        void point(LocalLink link,int x,int y,int view,boolean click);
        void paired(LocalLink link);
        void choose(LocalLink link, Action action);
        void ended(LocalLink link, String reason);
    }
    private final Listener listener;
    private final Inet4Address local;
    private final int prefix;
    private final SecureRandom random = new SecureRandom();
    private final String authority;
    private final ServerSocket socket;
    private final long deadline;
    private volatile String peer;
    private volatile long lastContact;
    private long lastAction,lastPointer;
    private int appCount;
    public boolean paired(){return peer!=null;}
    public boolean stale(){return paired() && (System.nanoTime()-lastContact)>TimeUnit.SECONDS.toNanos(35);}
    public boolean active(){return !closed && !stale() && seconds()>0;}
    private volatile String code;
    private String marker;
    private volatile long wantsView;
    private volatile Socket current;
    boolean needsPreview(){return active() && paired() && wantsView>System.nanoTime();}
    private volatile boolean closed;
    private int failures;
    public String code() {return code;}
    public String url() {return "http://"+authority;}
    public int seconds(){return (int)Math.max(0,TimeUnit.NANOSECONDS.toSeconds(deadline-System.nanoTime()));}
    public LocalLink(Inet4Address address, int prefix, int port, Listener receiver) throws IOException {
        if (!address.isSiteLocalAddress() || prefix<8 || prefix>30) throw new IOException("Use a private Wi-Fi network.");
        local=address;
        this.prefix=prefix;
        listener=receiver;
        code=String.valueOf(10000000+random.nextInt(90000000));
        socket=new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(address,port),3);
            socket.setSoTimeout(750);
        } catch(IOException e) {socket.close(); throw e;}
        authority=address.getHostAddress()+":"+socket.getLocalPort();
        deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(5);
    }
    public void stop(){
        closed=true;
        code="";
        try{socket.close();}catch(IOException ignored){}
        Socket client=current;
        if(client!=null)try{client.close();}catch(IOException ignored){}
    }
    static boolean sameSubnet(Inet4Address a, InetAddress b, int prefix){
        if(!(b instanceof Inet4Address) || !b.isSiteLocalAddress()) return false;
        byte[] x=a.getAddress(), y=b.getAddress();
        for(int i=0; i<prefix; i++)
            if(((x[i/8]^y[i/8]) & (128 >> (i%8))) !=0) return false;
        return true;
    }
    public void run(){
        String reason="Pairing ended. Start again when ready.";
        try{
            while(active() && failures<5) {
                Socket s;
                try {s=socket.accept();} catch(SocketTimeoutException wait){continue;}
                current=s;
                try {
                    if(!closed && sameSubnet(local,s.getInetAddress(),prefix)){
                        s.setSoTimeout(1600);
                        s.setTcpNoDelay(true);
                        serve(s);
                    }
                } catch(IOException ignored){} finally {current=null;try{s.close();}catch(IOException ignored){}}
            }
            if(failures>=5) reason="Too many incorrect codes. Start again for a new code.";
            else if(stale())reason="Laptop disconnected. Pair again to reconnect.";
            else if(seconds()==0) reason="Five minutes elapsed. Start again to reconnect.";
        } catch(IOException e){reason="Connection closed.";}
        finally{
            boolean notify=!closed;
            stop();
            if(notify) listener.ended(this,reason);
        }
    }
    private String line(InputStream in,long cutoff)throws IOException {
        StringBuilder b=new StringBuilder();
        while(b.length()<1536 && System.nanoTime()<cutoff){
            int c=in.read();
            if(c<0) throw new EOFException();
            if(c=='\n') return b.toString();
            if(c!='\r') b.append((char)c);
        }
        throw new IOException("Request too large");
    }
    private void serve(Socket client)throws IOException {
        long cutoff=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);
        String address=client.getInetAddress().getHostAddress();
        InputStream in=new BufferedInputStream(client.getInputStream());
        String start=line(in,cutoff);
        int length=-1,total=0;
        String host=null,origin=null,type="";
        while(true) {
            String l=line(in,cutoff);
            if(l.length()==0) break;
            total+=l.length();
            int i=l.indexOf(':');
            if(total>8192 || i<=0) return;
            String key=l.substring(0,i).toLowerCase(Locale.US);
            String value=l.substring(i+1).trim();
            if(key.equals("host")){if(host!=null)return;host=value;}
            if(key.equals("origin")){if(origin!=null)return;origin=value;}
            if(key.equals("content-type")) type=value;
            if(key.equals("transfer-encoding")) return;
            if(key.equals("content-length")){
                if(length!=-1 || !SIZE.matcher(value).matches()) return;
                length=Integer.parseInt(value);
            }
        }
        if(!authority.equals(host) || (origin!=null && !url().equals(origin))) {reply(client,403,"Local requests only.");return;}
        if(!active())return;
        if(start.equals("GET /favicon.ico HTTP/1.1")){send(client,200,"image/x-icon","","");return;}
        if(start.equals("GET / HTTP/1.1")||start.equals("GET / HTTP/1.0")){
            reply(client,200,peer==null?enter(""):"This session is already paired. Reopen TV Link on the TV to start over.");
            return;
        }
        if(!(start.equals("POST / HTTP/1.1")||start.equals("POST / HTTP/1.0")) || length<=0 || length>180 ||
            !type.equals("application/x-www-form-urlencoded")){reply(client,400,"Use the address on your TV.");return;}
        StringBuilder data=new StringBuilder();
        for(int i=0;i<length;i++) {
            if(System.nanoTime()>=cutoff)return;
            int c=in.read(); if(c<0)return;
            data.append((char)c);
        }
        if(!active())return;
        String body=data.toString();
        if(peer==null) {
            if(!body.equals("code="+code)) {
                failures++;
                reply(client,403,failures>=5?"Pairing stopped. Start again on your TV.":enter("That code didn’t match. Check the TV and try again."));
                return;
            }
            code="";
            lastContact=System.nanoTime();
            peer=address;
            wantsView=lastContact+TimeUnit.SECONDS.toNanos(7);
            String ticket=Long.toHexString(random.nextLong())+Long.toHexString(random.nextLong())+Long.toHexString(random.nextLong());
            marker="ticket="+ticket+"&pick=";
            listener.paired(this);
            panel(client,ticket);return;
        }
        if(!peer.equals(address)||!body.startsWith(marker)){reply(client,403,"This TV is already paired.");return;}
        String choice=body.substring(marker.length());
        if(POLL.matcher(choice).matches() || choice.equals("QUIET")){
            lastContact=System.nanoTime();
            boolean quiet=choice.equals("QUIET");
            wantsView=quiet?0:lastContact+TimeUnit.SECONDS.toNanos(7);
            Frame frame=quiet?null:listener.preview();
            int seen=quiet||choice.length()==7?0:Integer.parseInt(choice.substring(7));
            String details=seconds()+"\n"+System.currentTimeMillis()+"\n"+listener.info()+"\n\n"+listener.events();
            sendStatus(client,details.getBytes("UTF-8"),frame,seen);return;
        }
        if(POINT.matcher(choice).matches()){
            boolean click=choice.startsWith("CLICK");
            int pos=choice.indexOf(','),pos2=choice.indexOf(',',pos+1);
            int x=Integer.parseInt(choice.substring(click?5:4,pos));
            int y=Integer.parseInt(choice.substring(pos+1,pos2));
            int view=Integer.parseInt(choice.substring(pos2+1));
            Frame visible=listener.preview();
            if(x>=1000 || y>=1000 || visible==null || view!=visible.view || !needsPreview()){
                send(client,409,"text/plain","Wait for the current TV Link screen.","");return;
            }
            long now=System.nanoTime();
            if((!click&&lastPointer!=0&&now-lastPointer<TimeUnit.MILLISECONDS.toNanos(120)) ||
               (click&&lastAction!=0&&now-lastAction<TimeUnit.MILLISECONDS.toNanos(300))){
                send(client,429,"text/plain","Wait a moment.","");return;
            }
            lastPointer=lastContact=now;if(click)lastAction=now;
            if(active())listener.point(this,x,y,view,click);
            send(client,200,"text/plain",click?"Click requested.":"Moved.","");return;
        }
        if(APP.matcher(choice).matches()){
            int index=Integer.parseInt(choice.substring(3));
            if(index>=appCount){send(client,400,"text/plain","App unavailable.","");return;}
            long now=System.nanoTime();
            if(lastAction!=0 && now-lastAction<TimeUnit.MILLISECONDS.toNanos(500)){
                send(client,429,"text/plain","Wait a moment.","");return;
            }
            lastContact=lastAction=now;
            if(active())listener.launch(this,index);
            send(client,200,"text/plain","App launch requested.","");return;
        }
        for(Action a:ACTIONS)if(a.name().equals(choice)){
            long now=System.nanoTime();
            if(a!=Action.END && lastAction!=0 && now-lastAction<TimeUnit.MILLISECONDS.toNanos(300)){
                send(client,429,"text/plain","Wait a moment before sending another command.","");return;
            }
            lastContact=lastAction=now;
            if(a==Action.END){
                try{send(client,200,"text/plain","Session ended.","");}
                finally{stop(); listener.choose(this,a);}
            }else{
                if(active())listener.choose(this,a);
                send(client,200,"text/plain","Requested "+a.label+".","");
            }
            return;
        }
        reply(client,400,"Unsupported choice.");
    }
    static String escape(String s){
        return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");
    }
    private String enter(String msg){
        return "<h2>Connect to your TV</h2><p>Enter the eight digits on the TV. Use a trusted network. This local connection is not encrypted.</p>"+
            "<form autocomplete=off method=post action='/'><label for=code>Pairing code</label>"+
            "<input name=code id=code inputmode=numeric pattern='[0-9]{8}' maxlength=8 required autofocus>"+
            "<button>Connect</button></form><p role=alert>"+msg+"</p>";
    }
    private void panel(Socket s,String ticket)throws IOException {
        String nonce=Long.toHexString(random.nextLong())+Long.toHexString(random.nextLong())+Long.toHexString(random.nextLong());
        StringBuilder b=new StringBuilder("<header><h2 id=state>Connected</h2><span id=time></span></header>")
            .append("<p id=notice role=status>Live status updates every two seconds. Keep this page open.</p>")
            .append("<div class=grid><section><h3>TV Link screen</h3><img id=view alt='TV Link on your TV' hidden>")
            .append("<p id=help>Preview is available only while TV Link is on screen.</p><h3>TV status</h3><div id=info>").append(escape(listener.info()))
            .append("</div><p id=clock></p><h3>Recent activity</h3><div id=events>").append(escape(listener.events()))
            .append("</div></section><section><form id=remote><input type=hidden name=ticket value='").append(ticket).append("'>");
        String[] apps=listener.apps();
        appCount=apps.length;
        if(appCount>0){
            b.append("<h3>App launcher</h3><select id=apps aria-label='TV app'>");
            for(int i=0;i<appCount;i++)b.append("<option value='APP").append(i).append("'>").append(escape(apps[i])).append("</option>");
            b.append("</select><button type=button value=LAUNCH>Open app</button>");
        }
        for(Action a:ACTIONS){
            if(a==Action.TEST)b.append("<h3>Diagnostics</h3>");
            if(a==Action.PLAY)b.append("<h3>Media controls</h3>");
            if(a==Action.DETAILS)b.append("<h3>Open on TV</h3>");
            b.append("<button type=button value=").append(a.name()).append(">").append(a.label).append("</button>");
        }
        b.append("</form><p>Media buttons go to the active player. On the TV, open TV Link and press Back to stop.</p></section></div>")
         .append("<script nonce='").append(nonce).append("'>")
         .append(PanelScript.CODE).append("</script>");
        reply(s,200,b.toString(),nonce);
    }
    private void reply(Socket client,int status,String content)throws IOException {reply(client,status,content,"");}
    private void reply(Socket client,int status,String content,String nonce)throws IOException {
        String html="<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"+
          "<title>TV Link</title><style>body{max-width:480px;margin:3vh auto;padding:18px;background:#061522;color:#f6faff;font:18px/1.45 system-ui,sans-serif}"+
          "h1{font-size:32px;color:#6df4c7;margin:0}h2{margin:.45em 0}p{color:#b4cbe7}p.info{white-space:pre-line;padding:12px 0;border-block:1px solid #37526e}"+
          "button,input{display:block;box-sizing:border-box;width:100%;font:600 18px system-ui,sans-serif;padding:13px;border:0;border-radius:12px;margin:9px 0;background:#17324a;color:white;cursor:pointer}"+
          "input{font-size:29px;letter-spacing:.16em}button:first-of-type,button:hover{background:#6df4c7;color:#061522}*:focus{outline:3px solid #fff;outline-offset:2px}</style>"+
          "<style>body:has(.grid){max-width:1100px}#view{width:100%;cursor:crosshair;outline:1px solid #37526e}#apps{color:white;background:#17324a;border:1px solid #37526e;border-radius:10px;min-width:0;font:16px system-ui}header{display:flex;align-items:center;justify-content:space-between}h3{margin:.6em 0 .3em;font-size:18px;color:#6df4c7}"+
          ".grid{display:grid;gap:24px;grid-template-columns:1fr 1fr}section{border-top:1px solid #37526e;min-width:0}#info,#events{white-space:pre-line;overflow-wrap:anywhere}"+
          "#events,section p{color:#b4cbe7;font-size:15px}#remote{display:grid;grid-template-columns:1fr 1fr;gap:8px}#remote button{margin:0;font-size:16px;padding:13px 7px}"+
          "#remote h3,#remote button:last-child{grid-column:1/-1}#remote button:last-child{margin-top:10px;background:#773843}button:disabled{opacity:.4}#clock{color:#ffd398}"+
          "@media(max-width:720px){.grid{grid-template-columns:1fr}}</style><body><h1>TV Link</h1>"+content+"</body></html>";
        send(client,status,"text/html",html,nonce);
    }
    private void sendStatus(Socket client,byte[] text,Frame frame,int seen)throws IOException {
        int id=frame==null?0:frame.id;
        byte[] image=frame!=null && id!=seen?frame.jpeg:null;
        int size=text.length+(image==null?0:image.length);
        String headers="HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: "+size+
            "\r\nX-Details: "+text.length+"\r\nX-Image: "+id+"\r\nX-View: "+(frame==null?0:frame.view)+
            "\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n\r\n";
        OutputStream out=client.getOutputStream();
        out.write(headers.getBytes("US-ASCII"));out.write(text);
        if(image!=null)out.write(image);
        out.flush();
    }
    private void send(Socket client,int status,String type,String html,String nonce)throws IOException {
        byte[] bytes=html.getBytes("UTF-8");
        String h="HTTP/1.1 "+status+(status==200?" OK":" Denied")+"\r\nContent-Type: "+type+"; charset=utf-8\r\nContent-Length: "+bytes.length+
          "\r\nConnection: close\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: same-origin"+
          "\r\nContent-Security-Policy: default-src 'none'; "+(nonce.length()>0?"script-src 'nonce-"+nonce+"'; connect-src 'self'; img-src blob:; ":"")+"style-src 'unsafe-inline'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'\r\n\r\n";
        OutputStream out=client.getOutputStream();out.write(h.getBytes("US-ASCII"));out.write(bytes);out.flush();
    }
}
