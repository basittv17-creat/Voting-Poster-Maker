#!/usr/bin/env bash
# Run exactly one Android instrumentation task and preserve diagnostics on failure.
set -u

task="${1:-}"
case "$task" in
  connectedPlayDebugAndroidTest|connectedSamsungDebugAndroidTest|connectedWebDebugAndroidTest)
    ;;
  *)
    echo "Unsupported Android device-test task: $task" >&2
    exit 64
    ;;
esac

set +e
./gradlew --no-daemon "$task"
test_status=$?
set -e

if [ "$test_status" -ne 0 ]; then
  echo "===== Android instrumentation XML failure details ====="
  find app/build/outputs/androidTest-results/connected -type f -name '*.xml' -print -exec cat {} \; 2>/dev/null || true

  echo "===== Recent Android crash diagnostics ====="
  adb logcat -b all -d -v time -t 3000 2>/dev/null |
    grep -E "FATAL EXCEPTION|AndroidRuntime|ANR in|Fatal signal|Process .* has died|lmkd|lowmemorykiller" |
    tail -200 || true

  echo "===== Application process memory ====="
  adb shell dumpsys meminfo com.awisogera.votingpostermaker 2>/dev/null || true
fi

exit "$test_status"
