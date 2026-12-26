// SPDX-License-Identifier: GPL-3.0
// java -cp morphe-desktop-all.jar tests/CompanionCheck.java maps.apk on|off
// Select all three companion features or omit all three, keeping Customization screen.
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
                           "Locality.enabled","localityPatched");
        var remaining = new HashSet<>(gates.keySet());
        remaining.addAll(gates.values());
        remaining.add("CompanionActions");
        var apk = DexFileFactory.loadDexContainer(new File(args[0]), Opcodes.getDefault());
        for (var dex : apk.getDexEntryNames()) {
            for (var cls : apk.getEntry(dex).getDexFile().getClasses()) {
                String type = cls.getType();
                if (type.equals("Lorg/ungoogled/addon/androidauto/CompanionActions;"))
                    remaining.remove("CompanionActions");
                if (!type.matches("Lorg/ungoogled/ui/(Locality|Shapes);")) continue;
                for (var method : cls.getMethods()) {
                    String name = method.getName();
                    String key = type.substring(type.lastIndexOf('/')+1,type.length()-1)+"."+name;
                    if (type.endsWith("/Shapes;") && gates.containsValue(name)) {
                        var first = method.getImplementation().getInstructions().iterator().next();
                        if (!(first instanceof NarrowLiteralInstruction n) || n.getNarrowLiteral()!=expected)
                            throw new AssertionError(key+" expected "+expected);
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
        System.out.println("Companion markers="+expected+" and preference reads present");
    }
}
