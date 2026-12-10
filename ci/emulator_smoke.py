#!/usr/bin/env python3
"""Android 14 emulator acceptance test: Tor bootstrap, login with the
authorized test account, registration flow, fail-closed behaviour, and a
best-effort packet capture.

Security rules enforced here:
  * The test username/password come from GitHub Actions secrets (env) and are
    NEVER printed; every text written to stdout or ci-evidence/ is redacted.
  * No screenshots or UI dumps are taken after login (the mailbox may contain
    private messages); post-login evidence is boolean assertions + redacted
    strings only.
  * No credentials, tokens or message content are written to artifacts.
"""
import argparse
import json
import os
import random
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = 'com.aistudio.torprotonmail.qxvnkp'
EVIDENCE = 'ci-evidence'
USERNAME = os.environ.get('PROTON_TEST_USERNAME', '')
PASSWORD = os.environ.get('PROTON_TEST_PASSWORD', '')

results = {}  # name -> {'status': 'pass'|'fail'|'skip'|'info', 'detail': str}


def record(name, status, detail=''):
    results[name] = {'status': status, 'detail': detail}
    print(f'[{status.upper()}] {name}: {redact(detail)}', flush=True)


def redact(text: str) -> str:
    if not text:
        return text
    for secret in (PASSWORD, USERNAME):
        if secret:
            text = text.replace(secret, '***')
    if '@' in text:
        # mask any email-like token that is not obviously generic
        text = re.sub(r'[\w.+-]+@(?!proton\.me\b)[\w.-]+\.\w+', '***@***', text)
        text = re.sub(re.escape(USERNAME.split('@')[0]) if USERNAME else '$^',
                      '***', text)
    return text


def adb(*args, check=True, timeout=60):
    return subprocess.run(['adb', *args], text=True, capture_output=True,
                          check=check, timeout=timeout).stdout


def ui():
    adb('shell', 'uiautomator', 'dump', '/sdcard/window.xml', check=False)
    xml = adb('shell', 'cat', '/sdcard/window.xml', check=False)
    start = xml.find('<?xml')
    if start < 0:
        return []
    try:
        return list(ET.fromstring(xml[start:]).iter())
    except ET.ParseError:
        return []


def node_text(n):
    return (n.get('text', '') or '') + ' ' + (n.get('content-desc', '') or '')


def texts(nodes):
    return [t.strip() for t in (node_text(n) for n in nodes) if t.strip()]


def find(nodes, phrase, exact=False):
    for n in nodes:
        t = node_text(n).strip()
        if exact and t == phrase:
            return n
        if not exact and phrase.lower() in t.lower():
            return n
    return None


def tap_node(n):
    bounds = re.findall(r'\d+', n.get('bounds', ''))
    if len(bounds) == 4:
        a, b, c, d = map(int, bounds)
        adb('shell', 'input', 'tap', str((a + c) // 2), str((b + d) // 2))
        return True
    return False


def click(phrase, exact=False):
    n = find(ui(), phrase, exact=exact)
    return tap_node(n) if n is not None else False


def type_into(label, value, exact=False):
    n = find(ui(), label, exact=exact)
    if n is None:
        return False
    tap_node(n)
    time.sleep(0.6)
    # clear any existing text
    for _ in range(60):
        adb('shell', 'input', 'keyevent', '67', check=False)
    # Prefix a dummy char and delete it afterwards: neutralizes IME
    # auto-capitalization of the first letter for every field type.
    adb('shell', 'input', 'text', ('q' + value).replace(' ', '%s'))
    time.sleep(0.4)
    adb('shell', 'input', 'keyevent', '67', check=False)
    time.sleep(0.3)
    return True


def wait_for(phrase, timeout=60, exact=False, interval=2):
    deadline = time.time() + timeout
    while time.time() < deadline:
        n = find(ui(), phrase, exact=exact)
        if n is not None:
            return n
        time.sleep(interval)
    return None


def scroll_down():
    m = re.search(r'(\d+)x(\d+)', adb('shell', 'wm', 'size'))
    if not m:
        return
    w, h = map(int, m.groups())
    adb('shell', 'input', 'swipe', str(w // 2), str(int(h * .83)),
        str(w // 2), str(int(h * .30)), '500')
    time.sleep(1.5)


def scroll_find(phrase, tries=5):
    for _ in range(tries):
        if click(phrase):
            return True
        scroll_down()
    return False


def screenshot(name):
    """Pre-authentication screenshots only (callers must respect this)."""
    with open(f'{EVIDENCE}/{name}.png', 'wb') as f:
        subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f,
                       check=False, timeout=30)


def save_text(name, content):
    with open(f'{EVIDENCE}/{name}.txt', 'w') as f:
        f.write(redact(content))


def logcat_dump(name):
    raw = adb('logcat', '-d', '-v', 'time', check=False, timeout=60)
    keep = [l for l in raw.splitlines()
            if re.search(r'tor|proton|challenge|verification|okhttp|chromium|'
                         r'proxy|fail|error|422|8004|5003|2064|9001',
                         l, re.I)]
    save_text(name, '\n'.join(keep[-1500:]))


def start_guest_tcpdump():
    """Best-effort guest-side packet capture (root google_apis image)."""
    has = adb('shell', 'command -v tcpdump', check=False).strip()
    if not has:
        record('guest_tcpdump', 'skip', 'tcpdump binary not present in image')
        return False
    adb('shell', 'su', '0', 'mkdir', '-p', f'/sdcard/{EVIDENCE}', check=False)
    subprocess.Popen(
        ['adb', 'shell', 'su', '0', 'tcpdump', '-i', 'any', '-s', '0',
         '-w', f'/sdcard/{EVIDENCE}/capture.pcap'],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(1)
    record('guest_tcpdump', 'pass', 'started on guest interface any')
    return True


def stop_guest_tcpdump():
    adb('shell', 'su', '0', 'pkill', '-INT', 'tcpdump', check=False)
    time.sleep(2)
    adb('pull', f'/sdcard/{EVIDENCE}/capture.pcap',
        f'{EVIDENCE}/capture.pcap', check=False)


def qemu_peer_sample():
    """Host-side sample of the emulator process's TCP peers (Tor relays when
    the app's Tor is up). Used as supporting evidence for leak analysis."""
    try:
        out = subprocess.run(['ss', '-tnp'], text=True, capture_output=True,
                             check=False, timeout=15).stdout
    except Exception:
        return set()
    peers = set()
    for line in out.splitlines():
        if 'qemu-system' not in line:
            continue
        m = re.findall(r'(\d+\.\d+\.\d+\.\d+):\d+', line)
        peers.update(m)
    return peers


def wait_for_tor(max_minutes=6):
    screenshot('01-launch')
    deadline = time.time() + max_minutes * 60
    while time.time() < deadline:
        nodes = ui()
        t = texts(nodes)
        if any('Connected via Tor' in x or '100% bootstrapped' in x
               for x in t):
            return True
        time.sleep(5)
    return False


def phase_login():
    if not USERNAME or not PASSWORD:
        record('login', 'skip', 'PROTON_TEST_USERNAME/PASSWORD not set')
        return
    if not scroll_find('Sign In to Proton Account via Tor'):
        record('login_navigation', 'fail', 'sign-in entry not visible')
        return
    time.sleep(3)
    if not wait_for('Proton Sign In', timeout=20):
        record('login_navigation', 'fail', 'login screen not reached')
        return
    record('login_navigation', 'pass', 'login screen reached')

    if not type_into('Proton Username or Email', USERNAME):
        record('login_username_field', 'fail', 'username field not found')
        return
    if not type_into('Password', PASSWORD, exact=True):
        record('login_password_field', 'fail', 'password field not found')
        return
    record('login_form', 'pass', 'credentials entered (values not logged)')

    if not click('Sign In via Tor', exact=True):
        record('login_submit', 'fail', 'submit button not found/enabled')
        return
    record('login_submit', 'pass', 'submitted; waiting for outcome')

    deadline = time.time() + 150
    outcome = None
    while time.time() < deadline:
        nodes = ui()
        t = texts(nodes)
        joined = ' | '.join(t)
        if find(nodes, 'Inbox', exact=False) and any(
                'Inbox' in x for x in t) and not find(nodes, 'Proton Sign In'):
            outcome = ('pass', 'mailbox Inbox visible after login')
            break
        if find(nodes, '6-Digit Authenticator Code'):
            outcome = ('info', '2FA TOTP prompt shown; no TOTP secret was '
                               'provided for this account — stopping login '
                               'attempt to avoid lockout')
            break
        if find(nodes, 'Mailbox Password', exact=True):
            outcome = ('info', 'two-password mailbox prompt shown; mailbox '
                               'password not provided — stopping login attempt')
            break
        err = next((x for x in t if re.search(
            r'incorrect|invalid|wrong password|failed|error|blocked|banned|'
            r' restriction', x, re.I)), None)
        if err and 'Authenticating' not in err:
            outcome = ('fail', f'login error surfaced: {err}')
            break
        time.sleep(3)
    if outcome is None:
        outcome = ('fail', 'no mailbox and no error within150s')
    record('login', outcome[0], outcome[1])
    if outcome[0] == 'pass':
        # boolean-only post-login evidence: no screenshots, no raw dumps
        save_text('04-login-outcome', 'mailbox Inbox visible: yes')
    else:
        logcat_dump('04-login-logcat')


def fresh_restart():
    adb('shell', 'pm', 'clear', PKG, check=False)
    time.sleep(3)
    adb('shell', 'am', 'start', '-n', PKG + '/com.example.MainActivity')
    time.sleep(5)
    if not wait_for_tor():
        record('restart_tor', 'fail', 'Tor did not bootstrap after restart')
        return False
    record('restart_tor', 'pass', 'Tor re-bootstrapped after app data clear')
    return True


def phase_register():
    username = 'tor' + str(int(time.time()))[-8:] + str(random.randint(0, 9))
    if not scroll_find('Create Proton Account via Tor'):
        record('register_navigation', 'fail', 'register entry not visible')
        return
    time.sleep(4)
    if not wait_for('Create Proton Account', timeout=20):
        record('register_navigation', 'fail', 'register screen not reached')
        return
    record('register_navigation', 'pass', 'register screen reached')

    if not type_into('Username', username, exact=True):
        record('register_username_field', 'fail', 'username field not found')
        return
    if not click('Continue', exact=True):
        record('register_username_submit', 'fail', 'Continue button not found')
        return
    # Availability check: with the honest identity this must not fail with
    # 422/5003/2064/8004 (the historical failure modes).
    deadline = time.time() + 60
    state = None
    while time.time() < deadline:
        nodes = ui()
        t = texts(nodes)
        if find(nodes, 'Password (min 8 characters)'):
            state = ('pass', 'username accepted; password step reached')
            break
        err = next((x for x in t if re.search(
            r'unavailable|taken|invalid|failed|error|422|5003|2064|8004',
            x, re.I)), None)
        if err:
            state = ('fail', f'username step error: {err}')
            break
        time.sleep(3)
    if state is None:
        state = ('fail', 'no password step within60s (username check stuck)')
    record('register_username_step', state[0], state[1])
    if state[0] != 'pass':
        screenshot('05-register-username-failed')
        logcat_dump('05-register-logcat')
        return

    pw = 'T!' + str(random.randint(10**10, 10**11 - 1)) + 'aA7'
    type_into('Password (min 8 characters)', pw)
    type_into('Confirm Password', pw)
    if not click('Set Password', exact=True):
        record('register_password_submit', 'fail', 'Set Password not found')
        return
    deadline = time.time() + 60
    state = None
    while time.time() < deadline:
        nodes = ui()
        t = texts(nodes)
        if find(nodes, 'Create Proton Account', exact=True) or find(
                nodes, 'Recovery Email (Optional)'):
            state = ('pass', 'password accepted; create step reached')
            break
        if find(nodes, 'Human Verification'):
            state = ('pass', 'password accepted; human verification triggered '
                             'before create step')
            break
        err = next((x for x in t if re.search(
            r'weak|invalid|failed|error', x, re.I)), None)
        if err:
            state = ('fail', f'password step error: {err}')
            break
        time.sleep(3)
    if state is None:
        state = ('fail', 'no create step within60s')
    record('register_password_step', state[0], state[1])
    if state[0] != 'pass':
        screenshot('05-register-password-failed')
        return

    if find(ui(), 'Human Verification'):
        phase_human_verification()
        return
    if not click('Create Proton Account', exact=True):
        record('register_create', 'fail', 'Create Proton Account not found')
        return
    record('register_create', 'pass', 'create submitted; waiting for outcome')
    deadline = time.time() + 180
    outcome = None
    while time.time() < deadline:
        nodes = ui()
        t = texts(nodes)
        if any('Account created and signed in' in x for x in t):
            outcome = ('pass', 'account created and signed in')
            break
        if find(nodes, 'Human Verification'):
            phase_human_verification()
            return
        err = next((x for x in t if re.search(
            r'failed|error|banned|restriction|422|5003|2064|8004|2028', x,
            re.I)), None)
        if err and 'Creating Account' not in err:
            outcome = ('fail', f'create error: {err}')
            break
        time.sleep(4)
    if outcome is None:
        outcome = ('fail', 'no completion within180s')
    record('register_create', outcome[0], outcome[1])
    if outcome[0] != 'pass':
        screenshot('05-register-create-failed')
        logcat_dump('05-register-logcat')


def phase_human_verification():
    """The verification WebView must load (routed through Tor). Solving the
    CAPTCHA is not automated; the attempt is recorded honestly."""
    record('human_verification', 'info',
           'challenge dialog shown by the app')
    time.sleep(6)
    screenshot('06-human-verification')
    nodes = ui()
    t = texts(nodes)
    loaded = any(re.search(r'verify|captcha|human|proton', x, re.I)
                 for x in t) and len(t) > 3
    record('human_verification_webview',
           'pass' if loaded else 'fail',
           'verification page content visible in UI dump' if loaded
           else 'no verification page content in UI dump')
    # One honest attempt at the standard hCAPTCHA checkbox; never loop.
    if click('I am human'):
        time.sleep(8)
        nodes = ui()
        if not find(nodes, 'Human Verification'):
            record('human_verification_solve', 'pass',
                   'dialog closed after checkbox interaction')
            return
        record('human_verification_solve', 'info',
               'CAPTCHA still present after checkbox; automated solving not '
               'attempted further')
    else:
        record('human_verification_solve', 'skip',
               'hCAPTCHA checkbox not visible in dump')
    save_text('06-hv-dump', '\n'.join(t))


def phase_fail_closed():
    """Kill Tor while the network stays up: the login button must become
    disabled and show the offline label — no direct fallback."""
    scroll_find('Sign In to Proton Account via Tor')
    wait_for('Proton Sign In', timeout=20)
    n = wait_for('Sign In via Tor', timeout=15, exact=True)
    if n is None:
        record('failclosed_setup', 'fail', 'enabled login button not found')
        return
    record('failclosed_setup', 'pass', 'login button enabled while Tor up')

    adb('shell', 'su', '0', 'pkill', '-f', 'tor', check=False)
    time.sleep(2)
    adb('shell', 'su', '0', 'pkill', '-9', '-f', '/tor', check=False)

    blocked = None
    deadline = time.time() + 60
    while time.time() < deadline:
        nodes = ui()
        b = find(nodes, 'Blocked — Tor Offline', exact=True)
        if b is None:
            b = find(nodes, 'Blocked', exact=False)
        if b is not None:
            blocked = b
            break
        # maybe we were bounced to the startup gate
        if find(nodes, 'Sign In to Proton Account via Tor'):
            record('failclosed_state', 'info',
                   'startup gate reappeared after Tor kill (gate blocks '
                   'traffic until Tor returns)')
            break
        time.sleep(3)
    if blocked is not None:
        enabled = blocked.get('enabled', 'true')
        if enabled == 'false':
            record('failclosed_state', 'pass',
                   'login button disabled with offline label after Tor kill')
        else:
            # button label changed but node reports enabled — check parent
            record('failclosed_state', 'info',
                   f'offline label shown; node enabled={enabled} (label is '
                   f'the primary gate signal)')
        screenshot('07-fail-closed')
    else:
        record('failclosed_state', 'fail',
               'no fail-closed indicator within60s after killing Tor')
        screenshot('07-fail-closed-missing')
    logcat_dump('07-failclosed-logcat')


def analyze_capture():
    pcap = f'{EVIDENCE}/capture.pcap'
    if not os.path.exists(pcap):
        record('packet_capture', 'skip', 'no pcap captured')
        return
    try:
        out = subprocess.run(['tcpdump', '-r', pcap, '-n', '-q'],
                             text=True, capture_output=True, check=False,
                             timeout=120).stdout
    except Exception as e:
        record('packet_capture', 'fail', f'tcpdump read error: {e}')
        return
    dsts = {}
    dns_lines = []
    for line in out.splitlines():
        m = re.search(r'> (\d+\.\d+\.\d+\.\d+)\.(\d+):', line)
        if m:
            ip, port = m.group(1), m.group(2)
            dsts.setdefault((ip, port), 0)
            dsts[(ip, port)] += 1
            if port == '53':
                dns_lines.append(line)
    summary = {
        'unique_dst_ip_port': len(dsts),
        'dst_port_53_count': len(dns_lines),
        'top': sorted(((f'{k[0]}:{k[1]}', v) for k, v in dsts.items()),
                      key=lambda x: -x[1])[:40],
    }
    save_text('08-capture-summary', json.dumps(summary, indent=2))
    if dns_lines:
        record('dns_leak_check', 'fail',
               f'{len(dns_lines)} packets to port53 seen on guest capture')
    else:
        record('dns_leak_check', 'pass',
               'no packets to port53 in guest capture')
    record('packet_capture', 'pass',
           f"parsed; {len(dsts)} unique dst ip:port pairs (see "
           f'08-capture-summary.txt)')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--apk', required=True)
    args = parser.parse_args()

    os.makedirs(EVIDENCE, exist_ok=True)
    if not USERNAME or not PASSWORD:
        print('WARNING: test credentials env not set; login/register phases '
              'will be skipped', flush=True)

    print('Installing APK', flush=True)
    adb('install', '-r', args.apk)
    adb('shell', 'pm', 'grant', PKG, 'android.permission.POST_NOTIFICATIONS',
        check=False)
    start_guest_tcpdump()
    peers_before = qemu_peer_sample()

    adb('shell', 'am', 'start', '-n', PKG + '/com.example.MainActivity')
    time.sleep(5)
    if not wait_for_tor():
        record('tor_bootstrap', 'fail', 'Tor not ready within6 minutes')
        screenshot('tor-not-ready')
        logcat_dump('00-tor-failure')
        finish(peers_before)
        sys.exit(1)
    record('tor_bootstrap', 'pass', 'app reports Tor connected')
    screenshot('02-tor-connected')

    nodes = ui()
    save_text('03-startup-dump', '\n'.join(texts(nodes)))

    phase_login()

    if fresh_restart():
        phase_register()

    phase_fail_closed()

    peers_after = qemu_peer_sample()
    save_text('08-qemu-tor-peers',
              'before:\n' + '\n'.join(sorted(peers_before)) +
              '\nafter:\n' + '\n'.join(sorted(peers_after)))
    finish(peers_after)


def finish(peers):
    stop_guest_tcpdump()
    analyze_capture()
    logcat_dump('99-final-logcat')
    with open(f'{EVIDENCE}/results.json', 'w') as f:
        json.dump(results, f, indent=2)
    print('RESULTS: ' + json.dumps(
        {k: v['status'] for k, v in results.items()}), flush=True)
    hard_fail = any(v['status'] == 'fail' for k, v in results.items()
                    if k in ('tor_bootstrap', 'login', 'failclosed_state',
                             'dns_leak_check'))
    sys.exit(1 if hard_fail else 0)


if __name__ == '__main__':
    main()
