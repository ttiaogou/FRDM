#!/usr/bin/env bash
set -euo pipefail
pkg=com.freedom.rt01validation
runner="$pkg/com.freedom.conversation.api.Acceptance"
adb shell getprop ro.build.version.sdk | tee evidence/android-sdk.txt
adb shell getprop ro.product.cpu.abi | tee evidence/android-abi.txt
if page=$(adb shell getconf PAGE_SIZE 2>/dev/null); then
    printf '%s\n' "$page" | tee evidence/android-page-size.txt
else
    adb shell cat /proc/self/smaps > evidence/android-smaps.txt 2>/dev/null || true
    awk '/^KernelPageSize:/ && !seen {print $2*1024; seen=1} END {if (!seen) print "UNAVAILABLE (diagnostic only)"}' evidence/android-smaps.txt | tee evidence/android-page-size.txt
fi
adb install -r evidence/acceptance.apk | tee evidence/install.txt
adb shell pm clear "$pkg" | tee evidence/clear.txt
adb shell am instrument -w -r -e mode initial "$runner" 2>&1 | tee evidence/initial.txt
adb shell am force-stop "$pkg"
adb shell am instrument -w -r -e mode reopen "$runner" 2>&1 | tee evidence/reopen.txt
adb logcat -d -t 1500 > evidence/logcat.txt
python3 - <<'PY'
import re,pathlib
a=pathlib.Path('evidence/initial.txt').read_text()
b=pathlib.Path('evidence/reopen.txt').read_text()
for i in range(1,12):
    t=a if i<11 else b
    assert len(re.findall(r'^T%02d PASS ' % i,t,re.M))==1, 'missing or duplicate PASS T%02d' % i
assert ' FAIL ' not in a+b
assert 'REOPEN_SETUP PASS' in a
assert 'INSTRUMENTATION_CODE: -1' in a and 'INSTRUMENTATION_CODE: -1' in b
p=re.search(r'REOPEN_SETUP PASS .*pid=(\d+)',a)
q=re.search(r'T11 PASS .*pid=(\d+)',b)
assert p and q and p.group(1)!=q.group(1), 'new process not established'
print('CERTIFIED T01-T11: PASS; distinct process '+p.group(1)+' -> '+q.group(1))
PY
