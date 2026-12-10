#!/usr/bin/env python3
"""Credential-free emulator smoke test. Never collects mailbox or authentication data."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET

PKG = 'com.aistudio.torprotonmail.qxvnkp'
os.makedirs('ci-evidence', exist_ok=True)
def adb(*args, check=True):
    return subprocess.run(['adb', *args], text=True, capture_output=True, check=check, timeout=45).stdout

def ui():
    adb('shell', 'uiautomator', 'dump', '/sdcard/window.xml', check=False)
    xml = adb('shell', 'cat', '/sdcard/window.xml', check=False)
    start = xml.find('<?xml')
    if start < 0: return []
    try: return list(ET.fromstring(xml[start:]).iter())
    except ET.ParseError: return []

def texts(nodes): return [n.get('text', '') or n.get('content-desc', '') for n in nodes if n.get('text') or n.get('content-desc')]

def click(nodes, phrase):
    for n in nodes:
        if phrase.lower() in (n.get('text','') + ' ' + n.get('content-desc','')).lower():
            bounds = re.findall(r'\d+', n.get('bounds',''))
            if len(bounds)==4:
                a,b,c,d = map(int,bounds)
                adb('shell','input','tap',str((a+c)//2),str((b+d)//2));return True
    return False

def scroll_down():
    dimensions = re.search(r'(\d+)x(\d+)', adb('shell','wm','size'))
    if not dimensions: raise RuntimeError('Cannot determine emulator screen size')
    w,h = map(int, dimensions.groups())
    adb('shell','input','swipe',str(w//2),str(int(h*.83)),str(w//2),str(int(h*.30)),'500')
    time.sleep(2)

def scroll_find(phrase):
    for _ in range(5):
        nodes=ui()
        if click(nodes, phrase): return True
        scroll_down()
    return False

def screenshot(name):
    with open('ci-evidence/'+name+'.png','wb') as f:
        subprocess.run(['adb','exec-out','screencap','-p'],stdout=f,check=False,timeout=30)

print('Installing diagnostic APK',flush=True)
adb('install','-r','app/build/outputs/apk/debug/app-debug.apk')
adb('shell','pm','grant',PKG,'android.permission.POST_NOTIFICATIONS',check=False)
adb('shell','am','start','-n',PKG+'/com.example.MainActivity')
print('Waiting up to five minutes for real Tor bootstrap',flush=True)
for i in range(60):
    time.sleep(5); nodes=ui(); t=texts(nodes)
    if any('Connected via Tor' in x or '100% bootstrapped' in x for x in t):
        print('Tor connected according to UI',flush=True);break
    if i % 6 == 0: print('still waiting; visible:', ' | '.join(t[:12]),flush=True)
else:
    screenshot('tor-not-ready');print('FAIL: Tor not ready within deadline');sys.exit(1)
screenshot('tor-connected')
nodes=ui(); print('Startup screen labels:', ' | '.join(texts(nodes)),flush=True)
if not scroll_find('Sign In to Proton Account via Tor'):
    screenshot('sign-in-button-missing');print('FAIL: Sign in button not visible');sys.exit(1)
time.sleep(4);nodes=ui();t=texts(nodes);print('Sign-in screen labels:', ' | '.join(t),flush=True)
if not any('Proton Sign In' in s for s in t):
    screenshot('sign-in-screen-missing');print('FAIL: sign-in screen not reached');sys.exit(1)
adb('shell','input','keyevent','4');time.sleep(2)
if not scroll_find('Create Proton Account via Tor'):
    screenshot('register-button-missing');print('FAIL: registration entry not visible');sys.exit(1)
time.sleep(10); nodes=ui();t=texts(nodes);print('Registration screen labels:', ' | '.join(t),flush=True)
if not any('Create Proton Account' in s for s in t):
    screenshot('register-screen-missing');print('FAIL: registration screen not reached');sys.exit(1)
screenshot('register-entry');print('PASS: launch, Tor UI bootstrap, navigation to sign-in and registration entry. Live authentication and account creation not tested.')
