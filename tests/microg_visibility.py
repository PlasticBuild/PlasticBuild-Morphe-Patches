"""Verify patched Maps against the official MicroG-RE 8 APK, using androguard.
python3 tests/microg_visibility.py microg.apk location-only.apk account.apk
"""
import sys
from loguru import logger
from androguard.core.apk import APK

logger.remove()
android = '{http://schemas.android.com/apk/res/android}'
gms = APK(sys.argv[1])
package = gms.get_package()
assert package == "app.morphe.android.gms" and gms.get_androidversion_name() == "8.0.0"
action = "app.morphe.android.location.internal.GoogleLocationManagerService.START"
assert any(node.get(android + "name") == action for node in gms.get_android_manifest_xml().iter("action"))
for account, path in enumerate(sys.argv[2:]):
    app = APK(path)
    xml = app.get_android_manifest_xml()
    assert package in {p.get(android + "name") for p in xml.findall("queries/package")}, path
    services = [s for s in xml.iter("service") if s.get(android + "name") ==
                "org.ungoogled.addon.androidauto.NativeCarService"]
    assert len(services) == 1
    assert services[0].get(android + "process", app.get_package()) == app.get_package()
    settings = {m.get(android + "name"): m.get(android + "value") for m in xml.findall("application/meta-data")}
    assert (settings.get(package + ".SPOOFED_PACKAGE_NAME") == "com.google.android.apps.maps") == bool(account)
    print(path, "MicroG-RE visible, account support", bool(account))
