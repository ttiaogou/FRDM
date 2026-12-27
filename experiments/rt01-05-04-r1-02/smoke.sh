#!/usr/bin/env bash
set -euo pipefail
adb shell getprop ro.product.cpu.abi | tee evidence/device.txt
adb shell getconf PAGE_SIZE | tee -a evidence/device.txt
adb install evidence/native.apk
adb install evidence/cipher.apk
adb shell am instrument -w com.freedom.rt01experiment.frameworkdb/com.freedom.rt01experiment.Smoke | tee evidence/native-smoke.txt
grep -q RT01_SMOKE_OK evidence/native-smoke.txt
adb shell pm clear com.freedom.rt01experiment.cipher
adb shell am instrument -w com.freedom.rt01experiment.cipher/com.freedom.rt01experiment.Smoke | tee evidence/cipher-smoke.txt
grep -q RT01_SMOKE_OK evidence/cipher-smoke.txt
adb shell am force-stop com.freedom.rt01experiment.cipher
adb shell am instrument -w -e phase resume com.freedom.rt01experiment.cipher/com.freedom.rt01experiment.Smoke | tee evidence/cipher-key-resume.txt
grep -q RT01_KEY_RESUME_OK evidence/cipher-key-resume.txt
seed_pid=$(grep -oE 'pid=[0-9]+' evidence/cipher-smoke.txt | tail -1)
resume_pid=$(grep -oE 'pid=[0-9]+' evidence/cipher-key-resume.txt | tail -1)
test "$seed_pid" != "$resume_pid"
