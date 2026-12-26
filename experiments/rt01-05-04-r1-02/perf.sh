#!/usr/bin/env bash
set -euo pipefail
run_case() {
  local engine="$1" rep="$2" pkg status=0
  if [[ "$engine" == native ]]; then pkg=com.freedom.rt01experiment.frameworkdb; else pkg=com.freedom.rt01experiment.cipher; fi
  adb shell am instrument -w -e repeat "$rep" "$pkg/com.freedom.rt01experiment.Benchmark" | tee "evidence/$engine-$rep-perf.txt" || status=1
  adb exec-out run-as "$pkg" cat "files/r1-03-$rep-samples.csv" > "evidence/$engine-$rep-samples.csv" || status=1
  adb exec-out run-as "$pkg" cat "files/r1-03-$rep-metrics.csv" > "evidence/$engine-$rep-metrics.csv" || status=1
  grep -q "RT01_PERF_OK repeat=$rep" "evidence/$engine-$rep-perf.txt" || status=1
  return "$status"
}
failed=0
for pair in 'native 1' 'cipher 1' 'cipher 2' 'native 2' 'native 3' 'cipher 3'; do
  read -r engine rep <<< "$pair"
  run_case "$engine" "$rep" || failed=1
done
python3 -P perf_report.py evidence | tee evidence/perf-summary.txt || failed=1
exit "$failed"
