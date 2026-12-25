package net.tvlink.local;

import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** A single temporary, foreground-only connection. No general purpose command interface. */
public final class LocalLink implements Runnable {
    public enum Action {
        DETAILS("YouTube app info"), WATCH("Open YouTube"), CLOCK("Date and time"),
        WIFI("Wi-Fi settings"), WEB("YouTube in browser"), END("Disconnect");
        final String label;
        Action(String label) { this.label=label; }
    }
    public interface Listener {
        String info();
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
    private String peer;
    private volatile String code;
    private String ticket;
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
    public void stop(){closed=true; try{socket.close();}catch(IOException ignored){}}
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
            while(!closed && seconds()>0 && failures<5) {
                Socket s;
                try {s=socket.accept();} catch(SocketTimeoutException wait){continue;}
                try {
                    if(sameSubnet(local,s.getInetAddress(),prefix)){
                        s.setSoTimeout(2200);
                        serve(s);
                    }
                } catch(IOException ignored){} finally {try{s.close();}catch(IOException ignored){}}
            }
            if(failures>=5) reason="Too many incorrect codes. Start again for a new code.";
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
            if(key.equals("origin")) origin=value;
            if(key.equals("content-type")) type=value;
            if(key.equals("transfer-encoding")) return;
            if(key.equals("content-length")){
                if(length!=-1 || !value.matches("[0-9]{1,3}")) return;
                length=Integer.parseInt(value);
            }
        }
        if(!authority.equals(host) || (origin!=null && !url().equals(origin))) {reply(client,403,"Local requests only.");return;}
        if(start.matches("GET / HTTP/1\\.[01]")){
            reply(client,200,peer==null?enter(""):"This session is already paired. Reopen TV Link on the TV to start over.");
            return;
        }
        if(!start.matches("POST / HTTP/1\\.[01]") || length<=0 || length>180 ||
            !type.equals("application/x-www-form-urlencoded")){reply(client,400,"Use the address on your TV.");return;}
        StringBuilder data=new StringBuilder();
        for(int i=0;i<length;i++) {
            if(System.nanoTime()>=cutoff)return;
            int c=in.read(); if(c<0)return;
            data.append((char)c);
        }
        if(closed || seconds()<1)return;
        String body=data.toString();
        if(peer==null) {
            if(!body.equals("code="+code)) {
                failures++;
                reply(client,403,failures>=5?"Pairing stopped. Start again on your TV.":enter("That code didn’t match. Check the TV and try again."));
                return;
            }
            code="";
            peer=address;
            ticket=Long.toHexString(random.nextLong())+Long.toHexString(random.nextLong())+Long.toHexString(random.nextLong());
            listener.paired(this);
            panel(client);return;
        }
        String marker="ticket="+ticket+"&pick=";
        if(!peer.equals(address)||!body.startsWith(marker)){reply(client,403,"This TV is already paired.");return;}
        String choice=body.substring(marker.length());
        if(choice.equals("REFRESH")) {panel(client);return;}
        for(Action a:Action.values())if(a.name().equals(choice)){
            reply(client,200,"<h2>"+a.label+"</h2><p>Session ended. Check the TV. To connect again, return to TV Link and choose Start pairing.</p>");
            if(!closed && seconds()>0){stop();listener.choose(this,a);}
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
    private void panel(Socket s)throws IOException {
        StringBuilder b=new StringBuilder("<h2>Connected</h2><p class=info>").append(escape(listener.info())).append("</p>")
            .append("<form method=post action='/'><input type=hidden name=ticket value='").append(ticket)
            .append("'><button name=pick value=REFRESH>Refresh status</button><p>Opening another screen ends this connection. Use the TV remote to make changes.</p>");
        for(Action a:Action.values())b.append("<button name=pick value=").append(a.name()).append(">").append(a.label).append("</button>");
        reply(s,200,b.append("</form>").toString());
    }
    private void reply(Socket client,int status,String content)throws IOException {
        String html="<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"+
          "<title>TV Link</title><style>body{max-width:480px;margin:3vh auto;padding:18px;background:#061522;color:#f6faff;font:18px/1.45 system-ui,sans-serif}"+
          "h1{font-size:32px;color:#6df4c7;margin:0}h2{margin:.45em 0}p{color:#b4cbe7}p.info{white-space:pre-line;padding:12px 0;border-block:1px solid #37526e}"+
          "button,input{display:block;box-sizing:border-box;width:100%;font:600 18px system-ui,sans-serif;padding:13px;border:0;border-radius:12px;margin:9px 0;background:#17324a;color:white;cursor:pointer}"+
          "input{font-size:29px;letter-spacing:.16em}button:first-of-type,button:hover{background:#6df4c7;color:#061522}*:focus{outline:3px solid #fff;outline-offset:2px}</style>"+
          "<body><h1>TV Link</h1>"+content+"</body></html>";
        byte[] bytes=html.getBytes("UTF-8");
        String h="HTTP/1.1 "+status+(status==200?" OK":" Denied")+"\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "+bytes.length+
          "\r\nConnection: close\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer"+
          "\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'\r\n\r\n";
        OutputStream out=client.getOutputStream();out.write(h.getBytes("US-ASCII"));out.write(bytes);out.flush();
    }
}
