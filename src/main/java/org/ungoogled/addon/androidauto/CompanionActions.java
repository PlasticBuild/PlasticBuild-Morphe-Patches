package org.ungoogled.addon.androidauto;

import android.content.Context;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Optional bearinmindcat integration. Only the current car window owns its actions. */
final class CompanionActions {
    enum Kind { HOME, WORK, WAZE }
    static final class Target {
        final Kind kind;
        final String destination;
        final View source;
        Target(Kind k,String d,View v){kind=k;destination=d;source=v;}
        boolean same(Target other){
            return other!=null && kind==other.kind && source==other.source && destination.equals(other.destination);
        }
        String title(){return kind==Kind.HOME?"Home":kind==Kind.WORK?"Work":"Drive with Waze";}
    }

    private final Context context;
    private final Method home, drive, locality, alerts, chime, kinds, camera;
    private List<Target> offered=Collections.emptyList();
    private TextView badge;

    CompanionActions(Context c){
        context=c;
        alerts=option("WazeAlerts","enabled");
        chime=option("WazeAlerts","chime");
        kinds=option("WazeAlerts","kinds");
        camera=option("SpeedCameras","enabled");
        home=option("Shapes","homeChipEnabled");
        drive=option("Shapes","driveWithWazeEnabled");
        locality=option("Locality","enabled");
    }

    // Reflection keeps older sources and the standalone add-on loadable. A missing
    // member disables just its own feature, never the native navigation session.
    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName("org.ungoogled.ui."+name,false,CompanionActions.class.getClassLoader());
    }
    private static Method option(String owner,String name){
        try{return type(owner).getMethod(name,Context.class);}
        catch(Exception|LinkageError missing){return null;}
    }
    private boolean enabled(Method m){
        try{return m!=null && Boolean.TRUE.equals(m.invoke(null,context));}
        catch(Exception|LinkageError unavailable){return false;}
    }
    private static Object field(Class<?> c,Object owner,String name)throws Exception{
        Field f=c.getDeclaredField(name);f.setAccessible(true);return f.get(owner);
    }
    static String coordinates(double lat,double lng){
        if(!Double.isFinite(lat)||!Double.isFinite(lng)||Math.abs(lat)>90||Math.abs(lng)>180||
                (lat==0 && lng==0))return null;
        return String.format(Locale.US,"%.7f,%.7f",lat,lng);
    }
    private void saved(List<Target> out,View source){
        try{
            Class<?> store=type("SavedStore");
            Method load=store.getDeclaredMethod("load",Context.class);load.setAccessible(true);
            load.invoke(null,context);
            synchronized(store){
                for(Kind kind:new Kind[]{Kind.HOME,Kind.WORK}){
                    Object p=field(store,null,kind==Kind.HOME?"home":"work");
                    if(p==null)continue;
                    String dest=coordinates((Double)field(p.getClass(),p,"lat"),(Double)field(p.getClass(),p,"lng"));
                    if(dest!=null)out.add(new Target(kind,dest,source));
                }
            }
        }catch(Exception|LinkageError unavailable){out.clear();}
    }
    private boolean installed(){
        try{return context.getPackageManager().getApplicationInfo("com.waze",0).enabled;}
        catch(Exception missing){return false;}
    }
    private static boolean visible(View v){
        return v!=null && v.isShown() && v.getAlpha()>0 && v.getGlobalVisibleRect(new Rect());
    }
    private static View single(View root,String name){
        View found=null;
        for(View v:NativeOccupiedAreas.find(root,name)){
            if(!visible(v))continue;
            if(found!=null)return null;
            found=v;
        }
        return found;
    }
    private static String title(View v){
        if(!visible(v))return "";
        if(v instanceof TextView)return ((TextView)v).getText().toString().trim();
        String result="";
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){
                String t=title(g.getChildAt(i));
                if(!t.isEmpty())result+= (result.isEmpty()?"":", ")+t;
            }
        }
        return result;
    }
    private List<Target> read(View root,boolean guiding){
        if(guiding || root==null || !root.isAttachedToWindow())return Collections.emptyList();
        List<Target> result=new ArrayList<>();
        try{
            if(enabled(drive) && NativeRoutePreview.find(root)!=null){
                // Use only the currently displayed place title. Never substitute the
                // last keyboard query, an arbitrary result or a phone destination.
                View place=single(root,"place_details_title");
                String query=title(place);
                if(!query.isEmpty() && query.length()<=320 && installed())
                    result.add(new Target(Kind.WAZE,query,place));
            }else if(enabled(home) && single(root,"place_details_card_navigation_footer")==null){
                View search=single(root,"main_suggested_destinations_search_box");
                if(search!=null)saved(result,search);
            }
        }catch(RuntimeException|LinkageError unavailable){result.clear();}
        return result;
    }
    List<Target> actions(){return offered;}
    boolean current(Target target,View root,boolean guiding){
        if(!offered.contains(target))return false;
        for(Target now:read(root,guiding))if(target.same(now))return true;
        return false;
    }
    boolean refresh(View root,boolean guiding,Rect visibleArea){
        List<Target> next=read(root,guiding);
        try{showLocality(root,guiding?guidanceText():null,visibleArea);}
        catch(RuntimeException|LinkageError ignored){removeBadge();}
        if(offered.size()==next.size()){
            boolean same=true;
            for(int i=0;i<next.size();i++)same&=next.get(i).same(offered.get(i));
            if(same)return false;
        }
        offered=next;
        return true;
    }
    // Android Auto can start Maps without a phone Activity. In that case
    // let the selected provider load its own settings once, as Shapes.wrap does.
    void guidanceStarted(){
        if(enabled(alerts) && enabled(chime))initialize("WazeAlerts");
        if(enabled(camera))initialize("SpeedCameras");
    }
    private void initialize(String name){
        try{
            Class<?> provider=type(name);
            if(Boolean.FALSE.equals(field(provider,null,"ON"))){
                Method refresh=provider.getDeclaredMethod("refresh",Context.class);
                refresh.setAccessible(true);
                refresh.invoke(null,context);
            }
        }catch(Exception|LinkageError ignored){}
    }

    // Read the companion's existing ahead reports. Never bind Waze, start GPS,
    // download camera data, or trigger a second sound from the car renderer.
    private String guidanceText(){
        String warning=warningText();
        return warning!=null?warning:localText();
    }
    private String warningText(){
        boolean waze=enabled(alerts) && enabled(chime);
        boolean cameras=enabled(camera);
        if(!waze && !cameras)return null;
        try{
            int mask=waze?(Integer)kinds.invoke(null,context):0;
            String[] symbols=waze?(String[])field(type("WazeAlerts"),null,"KIND_EMOJI"):null;
            Class<?> ahead=type("Ahead");
            double nearest=Double.POSITIVE_INFINITY;
            String report=null;
            synchronized(ahead){
                long now=android.os.SystemClock.elapsedRealtime();
                long[] times=(long[])field(ahead,null,"at");
                String[] icons=(String[])field(ahead,null,"emoji");
                String[] labels=(String[])field(ahead,null,"label");
                double[] distances=(double[])field(ahead,null,"meters");
                for(int i=0;i<2;i++){
                    if(times[i]<=0 || now<times[i] || now-times[i]>10000)continue;
                    String icon=icons[i];
                    if(icon==null || labels[i]==null || labels[i].trim().isEmpty())continue;
                    if(i==0){
                        if(!waze)continue;
                        int kind=java.util.Arrays.asList(symbols).indexOf(icon);
                        if(kind<0 || (mask & (1<<kind))==0)continue;
                    }else if(!cameras || !("📷".equals(icon)||"🚦".equals(icon)||"🛑".equals(icon))){
                        // SpeedCameras also shares this slot with plate readers.
                        continue;
                    }
                    double d=distances[i];
                    if(!Double.isFinite(d)||d<0||d>=nearest)continue;
                    nearest=d;
                    report=icon+" "+labels[i].replace('\n',' ').replace('\r',' ');
                }
            }
            if(report==null)return null;
            Method miles=type("PowerSaving").getDeclaredMethod("miles");
            Method distance=ahead.getDeclaredMethod("distance",double.class,boolean.class);
            miles.setAccessible(true);distance.setAccessible(true);
            return report+"\n"+distance.invoke(null,nearest,miles.invoke(null));
        }catch(Exception|LinkageError unavailable){return null;}
    }
    private String localText(){
        if(!enabled(locality))return null;
        try{
            Class<?> c=type("Locality");
            if(!Boolean.TRUE.equals(field(c,null,"navigating")))return null;
            String label=(String)field(c,null,"label"),county=(String)field(c,null,"subLine");
            if(label==null || label.isEmpty())return null;
            return county==null||county.isEmpty()?label:label+"\n"+county;
        }catch(Exception|LinkageError missing){return null;}
    }
    private void removeBadge(){
        if(badge!=null && badge.getParent() instanceof ViewGroup)
            ((ViewGroup)badge.getParent()).removeView(badge);
        badge=null;
    }
    void clear(){offered=Collections.emptyList();removeBadge();}
    private void showLocality(View root,String text,Rect safe){
        if(text==null||!(root instanceof FrameLayout)||!root.isAttachedToWindow()){removeBadge();return;}
        if(badge!=null && badge.getParent()!=root)removeBadge();
        Context c=root.getContext();
        Rect bounds=new Rect(0,0,root.getWidth(),root.getHeight());
        if(safe!=null&&!bounds.intersect(safe)){removeBadge();return;}
        int gap=CarSettings.dp(c,8);
        bounds.inset(gap,gap);
        if(bounds.width()<gap*24||bounds.height()<gap*16){removeBadge();return;}
        TextView label=badge;
        if(label==null){
            label=new TextView(c);
            label.setGravity(Gravity.CENTER);label.setMaxLines(2);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setTextSize(15);label.setTextColor(0xffffffff);
            label.setPadding(gap,gap/2,gap,gap/2);
            android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(gap);bg.setColor(0xe520303c);label.setBackground(bg);
        }
        if(!text.contentEquals(label.getText()))label.setText(text);
        int max=Math.min(bounds.width()/2,CarSettings.dp(c,240));
        label.measure(View.MeasureSpec.makeMeasureSpec(max,View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        int w=label.getMeasuredWidth(), h=label.getMeasuredHeight();
        List<Rect> busy=NativeOccupiedAreas.of((ViewGroup)root);
        View anchor=single(root,"speed_limit_and_watermark_view");
        Rect speed=anchor==null?null:NativeOccupiedAreas.content(anchor,root);
        int y=speed==null?bounds.bottom-h:Math.min(bounds.bottom,speed.top-gap)-h;
        for(int top:new int[]{y,bounds.bottom-h,bounds.top}){
            Rect box=new Rect(bounds.right-w,top,bounds.right,top+h);
            if(!bounds.contains(box))continue;
            boolean clear=true;
            for(Rect other:busy)if(Rect.intersects(box,other)){clear=false;break;}
            if(!clear)continue;
            if(badge==null){
                badge=label;
                ((FrameLayout)root).addView(label,new FrameLayout.LayoutParams(w,h,Gravity.LEFT|Gravity.TOP));
            }else if(label.getLayoutParams().width!=w||label.getLayoutParams().height!=h){
                ViewGroup.LayoutParams lp=label.getLayoutParams();lp.width=w;lp.height=h;label.setLayoutParams(lp);
            }
            label.setX(box.left);label.setY(box.top);return;
        }
        removeBadge();
    }
}
