package net.tvlink.local;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class Home extends Activity {
    static final int BG=0xff061522, FG=0xfff8fbff, MINT=0xff6df4c7, SOFT=0xffb4cbe7, TILE=0xff153148;
    final Handler ui=new Handler();
    TextView data,title,number,note,timer;
    Button start;
    Diagnostics d;
    static boolean visible;
    static Home front;
    FrameLayout screen;
    View cursor;
    final Preview preview=new Preview(this);
    final Runnable capture=new Runnable(){public void run(){if(front==Home.this)preview.update();}};
    boolean keptAwake;
    String shownResult="";
    final ArrayList<Button> targets=new ArrayList<Button>();
    boolean hadPair;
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
        targets.add(b);
        b.setOnFocusChangeListener(new View.OnFocusChangeListener(){public void onFocusChange(View v,boolean focused){
            if(focused&&Live.current!=null){
                Live.current.event("TV focus · "+((Button)v).getText());
                preview.invalidate();
            }
        }});
        b.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            if(kind.equals("PAIR")){if(busy())stop();else ask();return;}
            if(Live.current!=null)Live.current.event("TV · "+((Button)v).getText());
            if(kind.equals("TEST"))d.test();
            else if(!Live.open(Home.this,d,LocalLink.Action.valueOf(kind)))
                Toast.makeText(Home.this,"This screen is unavailable on this TV.",Toast.LENGTH_SHORT).show();
            wake();
        }});
        return b;
    }
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        d=Diagnostics.get(this);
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
        // Some KitKat launchers leave touch mode active even on TVs with only a D-pad.
        start.setFocusableInTouchMode(true);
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
        data=text(panel,"",22,FG,false);data.setLineSpacing(px(4),1);
        text(outer,"Use the arrows and OK. Back here stops control.  ·  TV Link 1.2",19,SOFT,false);
        screen=new FrameLayout(this);
        screen.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        cursor=new View(this);
        GradientDrawable dot=new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);dot.setColor(0xffffaa48);
        dot.setStroke(px(3),BG);cursor.setBackground(dot);cursor.setVisibility(View.GONE);
        screen.addView(cursor,new FrameLayout.LayoutParams(px(23),px(23)));
        setContentView(screen);
        start.requestFocus();
    }
    @Override protected void onResume(){
        super.onResume();
        visible=true;front=this;d.findApp();d.refresh();
        if(Live.current!=null)Live.current.event("TV Link on screen");
        wake();
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus)clearPreview();
        else if(front==this){
            if(getCurrentFocus()==null)start.requestFocus();
            wake();
        }
    }
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(level>=TRIM_MEMORY_RUNNING_LOW)clearPreview();
    }
    @Override protected void onPause(){
        visible=false;front=null;clearPreview();ui.removeCallbacks(tick);
        Live l=Live.current;
        if(l!=null && l.link!=null && l.link.paired())l.event("Left TV Link");
        else if(busy())stop();
        super.onPause();
    }
    boolean busy(){return Live.approved || Live.current!=null;}
    void stop(){
        Live.approved=false;
        if(Live.current!=null)Live.current.end("Pairing stopped.");
        if(visible)paint();
    }
    @Override public void onBackPressed(){if(busy())stop();else super.onBackPressed();}
    void wake(){
        if(front!=this)return;
        ui.removeCallbacks(tick);
        tick.run();
    }
    private final Runnable tick=new Runnable(){public void run(){
        if(front!=Home.this)return;
        paint();
        if(hadPair && hasWindowFocus()){
            ui.removeCallbacks(capture);
            ui.postDelayed(capture,80);
        }
        long next=busy()?1000:3000;
        if(d.testing() || data.getText().toString().startsWith("Checking"))next=500;
        ui.postDelayed(this,next);
    }};
    void clearPreview(){ui.removeCallbacks(capture);preview.clear();}
    boolean canShow(){
        Live l=Live.current;
        return visible && front==this && hasWindowFocus() && l!=null && l.link!=null &&
            l.link.active() && l.link.paired() && hadPair && number.getVisibility()==View.GONE &&
            screen.getWidth()>0 && screen.getHeight()>0;
    }
    void pointer(int x,int y,boolean click){
        if(!canShow())return;
        int atX=x*screen.getWidth()/1000,atY=y*screen.getHeight()/1000;
        cursor.setX(atX-px(11));cursor.setY(atY-px(11));cursor.setVisibility(View.VISIBLE);
        if(!click)return;
        int[] origin=new int[2];screen.getLocationInWindow(origin);
        Rect bounds=new Rect();
        for(Button b:targets){
            if(b.isShown() && b.isEnabled() && b.getGlobalVisibleRect(bounds) &&
               bounds.contains(atX+origin[0],atY+origin[1])){
                preview.invalidate();b.requestFocus();b.performClick();return;
            }
        }
    }
    private void display(TextView v,String text){
        if(!android.text.TextUtils.equals(text,v.getText()))v.setText(text);
    }
    void paint(){
        Live service=Live.current;
        LocalLink link=service==null?null:service.link;
        boolean paired=link!=null&&link.paired();
        if(paired&&!hadPair){start.requestFocus();preview.invalidate();}
        hadPair=paired;
        display(start,paired?"Disconnect":busy()?"Cancel pairing":"Start pairing");
        display(title,paired?"Laptop connected":link!=null?link.url():"TV status");
        String code=link==null?"":link.code();
        boolean showCode=!paired && code.length()==8;
        display(number,showCode?code.substring(0,4)+"  "+code.substring(4):"");
        number.setVisibility(showCode?View.VISIBLE:View.GONE);
        timer.setVisibility(link==null?View.GONE:View.VISIBLE);
        if((link!=null)!=keptAwake){
            keptAwake=link!=null;
            if(keptAwake)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if(link!=null){
            int left=link.seconds();
            display(timer,"Time left   "+left/60+":"+(left%60<10?"0":"")+left%60);
            display(note,paired?"Only TV Link is visible to the laptop. Press Back here to disconnect.":
                "Open the address on your laptop. Enter the eight digits without spaces. Keep this screen open.");
        }else{
            String msg=Live.message;
            display(note,busy()?"Preparing the local connection…":(msg.length()>0?msg+"\n":"")+
             "Test YouTube here, or pair one laptop for live diagnostics and media controls. Use trusted Wi-Fi only.");
        }
        if(!shownResult.equals(d.result)){shownResult=d.result;preview.invalidate();}
        display(data,d.details());
    }
    private void ask(){
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Enable laptop control for five minutes?")
          .setMessage("One laptop can view and click inside TV Link, see diagnostics and app names, launch apps and use media controls. Other screens and typing stay private.\n\nControls stay active in other apps. Use trusted Wi-Fi only. The link is unencrypted. Return here and press Back to stop.")
          .setNegativeButton("Cancel",null)
          .setPositiveButton("Enable",new DialogInterface.OnClickListener(){public void onClick(DialogInterface dialog,int which){
              if(!visible||busy())return;
              Live.message="";Live.approved=true;
              try{
                  if(startService(new Intent(Home.this,Live.class).setAction("START"))==null)throw new IllegalStateException();
              }catch(RuntimeException failure){Live.approved=false;Live.message="Unable to start. Use the TV controls.";}
              wake();
          }}).create();
        dialog.show();
        Button cancel=dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
        cancel.setFocusableInTouchMode(true);
        cancel.requestFocus();
    }
}
