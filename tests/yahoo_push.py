"""python3 tests/yahoo_push.py standard.apk microg.apk microg-8.0.0.apk"""
import sys
from loguru import logger
from androguard.core.apk import APK

logger.remove()
ns = '{http://schemas.android.com/apk/res/android}'
provider = APK(sys.argv[3])
assert provider.get_package() == 'app.morphe.android.gms'
assert provider.get_androidversion_name() == '8.0.0'
service = provider.get_android_manifest_xml()
for action in ('app.morphe.android.c2dm.intent.REGISTER', 'app.morphe.iid.TOKEN_REQUEST'):
    assert any(a.get(ns+'name') == action for a in service.iter('action'))
for path, vendor in zip(sys.argv[1:3], ['com.google','app.morphe']):
    app = APK(path)
    assert app.get_package() == 'com.yahoo.mobile.client.android.mail'
    doc = app.get_android_manifest_xml()
    push = vendor+'.android.c2dm'
    if vendor == 'app.morphe':
        assert any(q.get(ns+'name') == provider.get_package() for q in doc.findall('queries/package'))
        for suffix in ['SEND','RECEIVE']:
            assert any(p.get(ns+'name') == push+'.permission.'+suffix for p in service.iter('permission'))
    assert push+'.permission.RECEIVE' in app.get_permissions()
    receiver, = [r for r in doc.iter('receiver') if r.get(ns+'name')=='com.google.firebase.iid.FirebaseInstanceIdReceiver']
    assert receiver.get(ns+'permission') == push+'.permission.SEND'
    assert any(a.get(ns+'name') == push+'.intent.RECEIVE' for a in receiver.iter('action'))
    print(vendor, 'matched push permissions and receiver')
