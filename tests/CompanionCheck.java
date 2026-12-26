// SPDX-License-Identifier: GPL-3.0
// java -cp morphe-desktop-all.jar tests/CompanionCheck.java maps.apk on|off [microg]
// Select all five companion features or omit all five, keeping Customization screen.
import com.android.tools.smali.dexlib2.*;
import com.android.tools.smali.dexlib2.iface.instruction.*;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import java.io.File;
import java.util.*;

class CompanionCheck {
    public static void main(String[] args) throws Exception {
        if (!Set.of("on","off").contains(args[1])) throw new IllegalArgumentException();
        int expected = args[1].equals("on") ? 1 : 0;
        var gates = Map.of("Shapes.driveWithWazeEnabled","driveWithWazePatched",
                           "Shapes.homeChipEnabled","homeChipPatched",
                           "WazeAlerts.enabled","wazeAlertsPatched",
                           "SpeedCameras.enabled","speedCamerasPatched",
                           "Locality.enabled","localityPatched");
        var remaining = new HashSet<>(gates.keySet());
        remaining.addAll(gates.values());
        remaining.add("CompanionActions");
        remaining.add("microgPatched");
        remaining.addAll(List.of("Ahead.at","Ahead.meters","Ahead.emoji","Ahead.label","Ahead.distance",
            "PowerSaving.miles","WazeAlerts.KIND_EMOJI","WazeAlerts.chime","WazeAlerts.kinds",
            "WazeAlerts.ON","WazeAlerts.refresh","SpeedCameras.ON","SpeedCameras.refresh",
            "CompanionActions.guidanceStarted","CompanionActions.warningText"));
        int microg = args.length==3 && args[2].equals("microg") ? 1 : 0;
        var apk = DexFileFactory.loadDexContainer(new File(args[0]), Opcodes.getDefault());
        for (var dex : apk.getDexEntryNames()) {
            for (var cls : apk.getEntry(dex).getDexFile().getClasses()) {
                String type = cls.getType();
                if (type.equals("Lorg/ungoogled/addon/androidauto/CompanionActions;"))
                    remaining.remove("CompanionActions");
                if (!type.matches("Lorg/ungoogled/ui/(Locality|Shapes|Ahead|PowerSaving|WazeAlerts|SpeedCameras);")
                    && !type.equals("Lorg/ungoogled/addon/androidauto/CompanionActions;")) continue;
                String owner=type.substring(type.lastIndexOf('/')+1,type.length()-1);
                for(var f:cls.getFields())remaining.remove(owner+"."+f.getName());
                for (var method : cls.getMethods()) {
                    String name = method.getName();
                    String key = type.substring(type.lastIndexOf('/')+1,type.length()-1)+"."+name;
                    if(!gates.containsKey(key))remaining.remove(key);
                    if (type.endsWith("/Shapes;") && (gates.containsValue(name)||name.equals("microgPatched"))) {
                        int want = name.equals("microgPatched") ? microg : expected;
                        // Account builds keep Maps account shortcuts instead of the local chip.
                        if(microg==1 && name.equals("homeChipPatched")) want=0;
                        var first = method.getImplementation().getInstructions().iterator().next();
                        if (!(first instanceof NarrowLiteralInstruction n) || n.getNarrowLiteral()!=want)
                            throw new AssertionError(key+" expected "+want);
                        remaining.remove(name);
                    }
                    if (!gates.containsKey(key)) continue;
                    boolean checked = false;
                    for (var ins : method.getImplementation().getInstructions()) {
                        if (!(ins instanceof ReferenceInstruction r) ||
                            !(r.getReference() instanceof MethodReference call)) continue;
                        if (call.getDefiningClass().equals("Lorg/ungoogled/ui/Shapes;") &&
                            call.getName().equals(gates.get(key))) checked=true;
                        if (checked && call.getName().equals("getBoolean")) remaining.remove(key);
                    }
                }
            }
        }
        if (!remaining.isEmpty()) throw new AssertionError(remaining);
        System.out.println("Companion markers="+expected+" microG-RE="+microg+" and preference reads present");
    }
}
