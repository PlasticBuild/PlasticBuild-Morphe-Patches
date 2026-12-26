// SPDX-License-Identifier: GPL-3.0
// java -cp morphe-desktop-all.jar tests/YahooPushCheck.java standard.apk microg.apk
import com.android.tools.smali.dexlib2.*;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import java.io.File;
import java.util.*;

class YahooPushCheck {
    static Map<String,Integer> routes(String path, boolean enabled) throws Exception {
        var apk = DexFileFactory.loadDexContainer(new File(path),Opcodes.getDefault());
        var result = new TreeMap<String,Integer>();
        for(var dex:apk.getDexEntryNames())for(var c:apk.getEntry(dex).getDexFile().getClasses()){
            String owner=c.getType();
            if(!(owner.startsWith("Lcom/google/firebase/messaging/") ||
                 owner.startsWith("Lcom/google/android/gms/cloudmessaging/")))continue;
            for(var method:c.getMethods()){
                var code=method.getImplementation();
                if(code==null)continue;
                for(var i:code.getInstructions()){
                    if(!(i instanceof ReferenceInstruction r && r.getReference() instanceof StringReference str))continue;
                    String v=str.getString();
                    if(!v.matches("(com.google|app.morphe)\\.(android\\.gms|iid\\.TOKEN_REQUEST|android\\.c2dm\\..*)"))continue;
                    if(v.startsWith("app.morphe.")!=enabled)throw new AssertionError(method+" "+v);
                    result.merge(v.substring(v.indexOf('.',4)+1),1,Integer::sum);
                }
            }
        }
        return result;
    }
    public static void main(String[] args)throws Exception{
        var normal=routes(args[0],false);
        var micro=routes(args[1],true);
        if(!normal.equals(micro)||normal.size()!=6)throw new AssertionError(normal+" vs "+micro);
        System.out.println("Matched notification routes "+micro);
    }
}
