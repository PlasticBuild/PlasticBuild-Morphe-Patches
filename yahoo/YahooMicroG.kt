// SPDX-License-Identifier: GPL-3.0
package app.jofslash.patches.yahoomail.notifications

import app.jofslash.patches.yahoomail.shared.Constants.COMPATIBILITY_YAHOO_MAIL
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.*
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.w3c.dom.Element

private const val CORE = "app.morphe.android.gms"
private const val PUSH = "com.google.android.c2dm"
private const val NEW_PUSH = "app.morphe.android.c2dm"
private val routes = mapOf(
    "com.google.android.gms" to CORE,
    "com.google.iid.TOKEN_REQUEST" to "app.morphe.iid.TOKEN_REQUEST",
    "$PUSH.permission.SEND" to "$NEW_PUSH.permission.SEND",
    "$PUSH.intent.REGISTER" to "$NEW_PUSH.intent.REGISTER",
    "$PUSH.intent.REGISTRATION" to "$NEW_PUSH.intent.REGISTRATION",
    "$PUSH.intent.RECEIVE" to "$NEW_PUSH.intent.RECEIVE"
)

private val mailPushManifest = resourcePatch {
    execute {
        document("AndroidManifest.xml").use { doc ->
            fun Element.nodes(name: String) = getElementsByTagName(name).let { list ->
                (0 until list.length).map { list.item(it) as Element }
            }
            fun Element.named(tag: String, name: String) = nodes(tag).singleOrNull {
                it.getAttribute("android:name")==name
            } ?: throw PatchException("Yahoo push manifest changed at $name")
            val root=doc.documentElement
            val receiver=root.named("receiver","com.google.firebase.iid.FirebaseInstanceIdReceiver")
            if(receiver.getAttribute("android:permission")!="$PUSH.permission.SEND")
                throw PatchException("Unexpected Yahoo push receiver permission")
            root.named("uses-permission","$PUSH.permission.RECEIVE")
                .setAttribute("android:name","$NEW_PUSH.permission.RECEIVE")
            receiver.setAttribute("android:permission","$NEW_PUSH.permission.SEND")
            receiver.named("action","$PUSH.intent.RECEIVE").setAttribute("android:name","$NEW_PUSH.intent.RECEIVE")
            val queries=root.nodes("queries").firstOrNull() ?: doc.createElement("queries").also {
                root.insertBefore(it,root.firstChild)
            }
            if(queries.nodes("package").none { it.getAttribute("android:name")==CORE })
                queries.appendChild(doc.createElement("package").apply { setAttribute("android:name",CORE) })
        }
    }
}

@Suppress("unused")
val yahooMicroG = bytecodePatch(
    name = "MicroG-RE for Yahoo Mail notifications",
    description = "Route Firebase push through MicroG-RE 8.0.0. Requires MicroG-RE with Cloud Messaging enabled. Without it, new mail notifications may stop. Yahoo sign-in is unchanged.",
    default = false
) {
    category("Notifications")
    compatibleWith(COMPATIBILITY_YAHOO_MAIL)
    dependsOn(mailPushManifest)
    execute {
        // Target the two push clients only. Keep all other Google integrations,
        // including account selection and credential providers, untouched.
        val clients=mutableListOf<ClassDef>()
        classDefForEach { cls ->
            if(cls.type.startsWith("Lcom/google/firebase/messaging/") ||
               cls.type.startsWith("Lcom/google/android/gms/cloudmessaging/")) clients.add(cls)
        }
        val found=mutableSetOf<String>()
        for(cls in clients){
            for(method in mutableClassDefBy(cls).methods){
                val code=method.implementation?.instructions?.toList() ?: continue
                for((i,ins) in code.withIndex()){
                    val value=((ins as? ReferenceInstruction)?.reference as? StringReference)?.string ?: continue
                    val route=routes[value] ?: continue
                    val reg=(ins as OneRegisterInstruction).registerA
                    method.replaceInstruction(i,"const-string/jumbo v$reg, \"$route\"")
                    found.add(value)
                }
            }
        }
        if(found!=routes.keys)throw PatchException("Yahoo push client changed. Missing routes: ${routes.keys-found}")
    }
}
