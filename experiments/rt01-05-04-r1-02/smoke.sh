#!/usr/bin/env bash
set -euo pipefail
adb shell getprop ro.product.cpu.abi | tee evidence/device.txt
adb shell getconf PAGE_SIZE | tee -a evidence/device.txt
adb install evidence/native.apk
adb install evidence/cipher.apk
adb shell am instrument -w com.freedom.rt01experiment.frameworkdb/com.freedom.rt01experiment.Smoke | tee evidence/native-smoke.txt
grep -q RT01_SMOKE_OK evidence/native-smoke.txt
adb shell am instrument -w com.freedom.rt01experiment.cipher/com.freedom.rt01experiment.Smoke | tee evidence/cipher-smoke.txt
grep -q RT01_SMOKE_OK evidence/cipher-smoke.txt
