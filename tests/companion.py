"""Run python3 tests/companion.py ECJ_JAR. Exercise the car actions against a simulated companion."""
from pathlib import Path
import subprocess, sys, tempfile

src = next((Path(__file__).resolve().parents[1]/'src').rglob('CompanionActions.java')).read_text()
# Stand in for Android view geometry and companion class loading only.
src = '\n'.join(line for line in src.splitlines() if not line.startswith(('package ', 'import android.')))
src = src[:src.index('    private void removeBadge')] + '''
    void clear(){offered=Collections.emptyList();removeBadge();}
    String local;
    void showLocality(View root,String value,Rect safe){local=value;}
    void removeBadge(){local=null;}
}
'''
src = src.replace('"org.ungoogled.ui."+name','name')
src=src.replace('android.os.SystemClock.elapsedRealtime()', 'Ahead.now')
src += """
class Context {
    boolean enabled=true;
    Context getPackageManager(){return this;}
    Context getApplicationInfo(String packageName,int flags){assert packageName.equals("com.waze");return this;}
}
class Rect {}
class View {
    boolean attached=true, shown=true, preview;
    java.util.Map<String,List<View>> children=new java.util.HashMap<>();
    boolean isAttachedToWindow(){return attached;}
    boolean isShown(){return shown;}
    float getAlpha(){return 1;}
    boolean getGlobalVisibleRect(Rect r){return shown;}
}
class ViewGroup extends View {
    int getChildCount(){return 0;}
    View getChildAt(int index){throw new AssertionError();}
}
class TextView extends View { String text; String getText(){return text;} }
class NativeOccupiedAreas {
    static List<View> find(View root,String name){return root.children.getOrDefault(name,List.of());}
}
class NativeRoutePreview { static View find(View root){return root.preview?root:null;} }
class Shapes {
    static boolean drive,home,drivePatched,homePatched;
    public static boolean driveWithWazeEnabled(Context c){return drivePatched && drive;}
    public static boolean homeChipEnabled(Context c){return homePatched && home;}
}
class SavedStore {
    static class Place {double lat,lng;Place(double y,double x){lat=y;lng=x;}}
    static Place home=new Place(32,-84),work=new Place(0,0);
    static void load(Context c){}
}
class Locality {
    static boolean patched;
    static boolean navigating,active;
    static String label="City, ST",subLine="County";
    public static boolean enabled(Context c){return patched && active;}
}
class WazeAlerts {
    static boolean ON; static int loads; static void refresh(Context c){ON=true;loads++;}
    static boolean patched,active,sound=true;
    static int mask=1;
    static String[] KIND_EMOJI={"👮","💥","⚠️","🚗","🚧","📷","❗"};
    public static boolean enabled(Context c){return patched && active;}
    public static boolean chime(Context c){return sound;}
    public static int kinds(Context c){return mask;}
}
class SpeedCameras {
    static boolean ON; static int loads; static void refresh(Context c){ON=true;loads++;}
    static boolean patched,active;
    public static boolean enabled(Context c){return patched && active;}
}
class Ahead {
    static long now=20000;
    static long[] at={19000,19000};
    static double[] meters={150,90};
    static String[] emoji={"👮","📷"},label={"Police","Camera"};
    static String distance(double d,boolean miles){return (int)d+" m";}
}
class PowerSaving { static boolean miles(){return false;} }
class Test {
    public static void main(String[] args){
        Context c=new Context(); View root=new View();
        CompanionActions ui=new CompanionActions(c);
        root.children.put("main_suggested_destinations_search_box",List.of(new View()));
        assert !ui.refresh(root,false,null) && ui.actions().isEmpty();
        Shapes.home=true;
        assert !ui.refresh(root,false,null) && ui.actions().isEmpty();
        Shapes.homePatched=true;
        assert ui.refresh(root,false,null) && ui.actions().size()==1;
        var home=ui.actions().get(0);
        assert "Home".equals(home.title()) && "32.0000000,-84.0000000".equals(home.destination);
        assert !ui.refresh(root,false,null) && ui.current(home,root,false);
        Shapes.home=false;assert !ui.current(home,root,false);
        Shapes.home=true;
        SavedStore.home.lat=33;
        assert !ui.current(home,root,false);
        SavedStore.work.lng=1;
        assert ui.refresh(root,false,null) && ui.actions().size()==2;
        assert "Work".equals(ui.actions().get(1).title());
        assert CompanionActions.coordinates(Double.NaN,2)==null && CompanionActions.coordinates(0,181)==null;
        Shapes.home=false;Shapes.drive=true;
        root.children.clear();root.preview=true;
        TextView v=new TextView();v.text="A & B";
        root.children.put("place_details_title",List.of(v));
        ui.refresh(root,false,null);assert ui.actions().isEmpty();
        Shapes.drivePatched=true;
        c.enabled=false;ui.refresh(root,false,null);assert ui.actions().isEmpty();
        c.enabled=true;assert ui.refresh(root,false,null);
        var w=ui.actions().get(0);
        assert "Drive with Waze".equals(w.title()) && ui.current(w,root,false);
        assert !ui.current(w,root,true);
        v.text="C";assert !ui.current(w,root,false);
        v.text="A & B";root.preview=false;assert !ui.current(w,root,false);
        root.preview=true;Shapes.drive=false;assert !ui.current(w,root,false);
        Shapes.drive=true;root.children.put("place_details_title",List.of(v,new TextView()));
        assert ui.refresh(root,false,null) && ui.actions().isEmpty();
        Locality.navigating=true;ui.refresh(root,true,null);assert ui.local==null;
        Locality.active=true;ui.refresh(root,true,null);assert ui.local==null;
        Locality.patched=true;
        Locality.active=true;ui.refresh(root,true,null);assert ui.local.equals("City, ST\\nCounty");
        Locality.active=false;ui.refresh(root,true,null);assert ui.local==null;
        WazeAlerts.active=SpeedCameras.active=true;
        ui.refresh(root,true,null);assert ui.local==null;
        ui.guidanceStarted();assert !WazeAlerts.ON && !SpeedCameras.ON;
        WazeAlerts.patched=true;
        ui.guidanceStarted();ui.guidanceStarted();
        assert WazeAlerts.loads==1 && SpeedCameras.loads==0;
        ui.refresh(root,true,null);assert ui.local.equals("👮 Police\\n150 m");
        Ahead.emoji[0]="⚠️";Ahead.label[0]="Hazard";
        ui.refresh(root,true,null);assert ui.local==null;
        WazeAlerts.mask=4;ui.refresh(root,true,null);assert ui.local.contains("Hazard");
        WazeAlerts.sound=false;ui.refresh(root,true,null);assert ui.local==null;
        WazeAlerts.sound=true;WazeAlerts.mask=32;
        Ahead.emoji[0]="📷";Ahead.label[0]="Waze camera";
        ui.refresh(root,true,null);assert ui.local.contains("Waze camera");
        SpeedCameras.patched=true;
        ui.guidanceStarted();assert SpeedCameras.loads==1;
        ui.refresh(root,true,null);assert ui.local.equals("📷 Camera\\n90 m");
        Ahead.emoji[1]="📹";ui.refresh(root,true,null);assert ui.local.contains("Waze camera");
        WazeAlerts.active=false;ui.refresh(root,true,null);assert ui.local==null;
        Ahead.emoji[1]="📷";ui.refresh(root,false,null);assert ui.local==null;
        Ahead.now+=11000;ui.refresh(root,true,null);assert ui.local==null;
        Locality.active=true;ui.refresh(root,true,null);assert ui.local.contains("City");
        root.attached=false;ui.refresh(root,false,null);assert ui.actions().isEmpty();
        ui.clear();assert !ui.current(w,root,false);
        System.out.println("Passed companion options, coordinates, Waze gating, stale actions, locality and alert settings");
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    path = Path(tmp)/'Test.java'
    path.write_text(src)
    subprocess.run(['java','-jar',sys.argv[1],'-17','-nowarn','-proc:none','-d',tmp,str(path)],check=True)
    subprocess.run(['java','-ea','-cp',tmp,'Test'],check=True)
