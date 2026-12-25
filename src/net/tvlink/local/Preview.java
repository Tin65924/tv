package net.tvlink.local;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.*;

/** Own-window preview. At most one RGB565 bitmap and one JPEG job per activity. */
final class Preview {
    private static final ExecutorService codec=new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,
        new LinkedBlockingQueue<Runnable>());
    private final Home home;
    private final Handler ui=new Handler();
    private Bitmap buffer;
    private ByteArrayOutputStream compressed;
    private boolean encoding;
    private int generation;
    private long lastDraw,retryAt;
    private boolean dirty=true;

    Preview(Home h){home=h;}
    private boolean allowed(Live s){
        return s!=null && s==Live.current && s.link!=null && s.link.needsPreview() && home.canShow();
    }
    void invalidate(){dirty=true;}
    void clear(){
        generation++;
        Live service=Live.current;
        if(service!=null && service.frame!=null){service.frame=null;service.viewId++;}
        if(home.cursor!=null)home.cursor.setVisibility(android.view.View.GONE);
        if(!encoding)release();
        lastDraw=0;dirty=true;
    }
    private void release(){
        if(buffer!=null){buffer.recycle();buffer=null;}
        compressed=null;
    }
    private void backOff(){
        retryAt=SystemClock.elapsedRealtime()+15000;
        encoding=false;
        clear();
    }
    void update(){
        final Live s=Live.current;
        if(!allowed(s)){
            if(buffer!=null || (s!=null&&s.frame!=null))clear();
            return;
        }
        long now=SystemClock.elapsedRealtime();
        if(encoding || now<retryAt || home.screen.isLayoutRequested())return;
        if(lastDraw!=0 && now-lastDraw<(dirty?450:12000))return;
        int width=home.d.lowMemory()?384:512;
        int height=Math.max(1,Math.min(width,width*home.screen.getHeight()/home.screen.getWidth()));
        final int token=generation;
        final LocalLink session=s.link;
        // The Android view tree can only be drawn on its UI thread.
        try{
            if(buffer!=null && (buffer.getWidth()!=width || buffer.getHeight()!=height))release();
            if(buffer==null){
                buffer=Bitmap.createBitmap(width,height,Bitmap.Config.RGB_565);
                compressed=new ByteArrayOutputStream(24576);
            }
            Canvas canvas=new Canvas(buffer);
            canvas.scale(width/(float)home.screen.getWidth(),height/(float)home.screen.getHeight());
            home.screen.draw(canvas);
            lastDraw=now;dirty=false;encoding=true;
            codec.execute(new Runnable(){public void run(){
                byte[] data=null;
                try{
                    compressed.reset();
                    if(buffer.compress(Bitmap.CompressFormat.JPEG,74,compressed))data=compressed.toByteArray();
                }catch(RuntimeException ignored){}catch(OutOfMemoryError low){}
                final byte[] jpeg=data;
                ui.post(new Runnable(){public void run(){
                    encoding=false;
                    if(generation!=token || session!=s.link || !allowed(s)){release();return;}
                    if(jpeg==null){backOff();return;}
                    s.frame=new LocalLink.Frame(++s.frameId,s.viewId,jpeg);
                }});
            }});
        }catch(RuntimeException unsupported){backOff();}
         catch(OutOfMemoryError low){backOff();}
    }
}
