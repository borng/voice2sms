#!/usr/bin/env bash
# Host-only self-test for test-sms-intent.sh's accessibility guard (R13 / OD71).
# No device: runs the canary against a fake adb that behaves like Android 16, where
# `am force-stop com.voice2sms` drops the package's service from
# enabled_accessibility_services and the service binds again only once the setting
# holds it and the app is launched.
#
#   ./tests/smoke/test-sms-intent-selftest.sh      # exit 0 = all cases pass
#
# Cases: restore + bind (exit 0), never binds (exit 4), not enabled before (left alone,
# no launch), crash run still restores (exit 1), another app's service survives,
# Ctrl-C / SIGTERM mid-run still restores.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CANARY="${SCRIPT_DIR}/test-sms-intent.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

OURS="com.voice2sms/com.voice2sms.GeminiSmsInterceptService"
OTHER="com.example.other/com.example.other.SomeA11yService"

cat >"$WORK/adb" <<'FAKE'
#!/usr/bin/env bash
# Fake adb. State lives in $FAKE_DIR: setting (enabled_accessibility_services),
# launched (1 after monkey), log (every command).
set -u
D="$FAKE_DIR"
echo "$*" >>"$D/log"
if [ "${1:-}" = "-s" ]; then shift 2; fi
setting() { cat "$D/setting"; }
case "$1" in
  get-state) echo device ;;
  logcat)
    if [ "${FAKE_CRASH:-0}" = 1 ]; then
      echo "12-04 10:00:00.000  1  1 E AndroidRuntime: FATAL EXCEPTION: main"
    fi ;;
  shell)
    shift
    case "$1 ${2:-}" in
      "pm list") echo "package:com.voice2sms" ;;
      "am force-stop")
        if [ "$3" = com.voice2sms ]; then
          tr ':' '\n' <"$D/setting" | grep -v '^com\.voice2sms/' | paste -sd: - >"$D/s.tmp" || true
          v="$(cat "$D/s.tmp")"; [ -n "$v" ] || v=null
          printf '%s' "$v" >"$D/setting"; echo 0 >"$D/launched"
          [ -n "${FAKE_STOP_SLEEP:-}" ] && sleep "$FAKE_STOP_SLEEP"
        fi ;;
      "date "*) echo "12-04 10:00:00.000" ;;
      "am start") : ;;
      "settings get")
        if [ "$4" = enabled_accessibility_services ]; then setting; echo; else echo 1; fi ;;
      "settings put")
        if [ "$4" = enabled_accessibility_services ]; then
          v="$5"; v="${v#\'}"; v="${v%\'}"; printf '%s' "$v" >"$D/setting"
        fi ;;
      "monkey -p") echo 1 >"$D/launched" ;;
      "dumpsys accessibility")
        bound=""
        if [ "${FAKE_NEVER_BIND:-0}" != 1 ] && [ "$(cat "$D/launched")" = 1 ] \
            && tr ':' '\n' <"$D/setting" | grep -q '^com\.voice2sms/'; then
          bound="Service[label=Voice2SMS, feedbackType[FEEDBACK_GENERIC], capabilities=1, eventTypes=TYPES_ALL_MASK, notificationTimeout=100, requestA11yButton=false]"
        fi
        echo "ACCESSIBILITY MANAGER (dumpsys accessibility)"
        echo "User state["
        echo "     attributes:{id=0, touchExplorationEnabled=false}"
        echo "     Bound services:{${bound}}"
        echo "     Enabled services:{{$(setting | sed 's/:/}, {/g')}}"
        echo "     Binding services:{}"
        echo "     Crashed services:{}" ;;
      *) : ;;
    esac ;;
esac
exit 0
FAKE
chmod +x "$WORK/adb"

pass=0; failed=0
check() {  # name, condition result (0 ok)
  if [ "$2" -eq 0 ]; then echo "  ok   $1"; pass=$((pass + 1)); else echo "  FAIL $1"; failed=$((failed + 1)); fi
}

# run_case NAME INITIAL_SETTING [ENV...] -> sets rc, out, final, D
run_case() {
  local name="$1" initial="$2"; shift 2
  D="$WORK/$name"; mkdir -p "$D"
  printf '%s' "$initial" >"$D/setting"; echo 0 >"$D/launched"; : >"$D/log"
  rc=0
  out="$(env FAKE_DIR="$D" ADB="$WORK/adb" SERIAL=FAKE123 ITERATIONS=2 WAIT_SECS=0 CLEANUP=0 \
    A11Y_BIND_SECS=2 "$@" bash "$CANARY" 2>&1)" || rc=$?
  final="$(cat "$D/setting")"
  echo "case $name: exit $rc"
}

has_ours() { tr ':' '\n' <<<"$1" | grep -qx "$OURS"; }

run_case restore "$OURS"
check "exit 0" "$([ "$rc" -eq 0 ]; echo $?)"
check "service back in the setting" "$(has_ours "$final"; echo $?)"
check "app launched once" "$([ "$(grep -c 'shell monkey' "$D/log")" -eq 1 ]; echo $?)"
check "SERIAL passed as -s" "$(grep -q '^-s FAKE123 shell am force-stop' "$D/log"; echo $?)"
check "reports bound" "$(grep -q 'enabled and bound' <<<"$out"; echo $?)"
check "saved before first force-stop" "$(awk '/settings get secure enabled_accessibility_services/ && !g {g=NR} /am force-stop/ && !f {f=NR} END {exit !(g && f && g < f)}' "$D/log"; echo $?)"

run_case neverbind "$OURS" FAKE_NEVER_BIND=1
check "exit 4" "$([ "$rc" -eq 4 ]; echo $?)"
check "clear FAIL message" "$(grep -q 'FAIL: .*accessibility service is not bound' <<<"$out"; echo $?)"
check "setting still restored" "$(has_ours "$final"; echo $?)"

run_case notenabled "$OTHER"
check "exit 0" "$([ "$rc" -eq 0 ]; echo $?)"
check "setting untouched" "$([ "$final" = "$OTHER" ]; echo $?)"
check "no launch" "$(! grep -q 'shell monkey' "$D/log"; echo $?)"
check "no settings put" "$(! grep -q 'settings put' "$D/log"; echo $?)"

run_case unset "null"
check "exit 0 when setting is null" "$([ "$rc" -eq 0 ]; echo $?)"
check "null left alone" "$([ "$final" = null ]; echo $?)"

run_case crash "$OURS" FAKE_CRASH=1
check "exit 1 (crash code kept)" "$([ "$rc" -eq 1 ]; echo $?)"
check "restored after a crash run" "$(has_ours "$final"; echo $?)"

run_case other "${OTHER}:${OURS}"
check "exit 0" "$([ "$rc" -eq 0 ]; echo $?)"
check "other service kept" "$(tr ':' '\n' <<<"$final" | grep -qx "$OTHER"; echo $?)"
check "ours restored" "$(has_ours "$final"; echo $?)"

run_case placeholder "$OURS" RECIPIENT=+12025550123
check "exit 2 on a 555-01xx recipient" "$([ "$rc" -eq 2 ]; echo $?)"
check "nothing sent to the phone" "$([ ! -s "$D/log" ]; echo $?)"

# Interrupted mid-run: SIGTERM while the fake force-stop sleeps.
D="$WORK/term"; mkdir -p "$D"; printf '%s' "$OURS" >"$D/setting"; echo 0 >"$D/launched"; : >"$D/log"
env FAKE_DIR="$D" ADB="$WORK/adb" ITERATIONS=3 WAIT_SECS=0 CLEANUP=0 A11Y_BIND_SECS=2 FAKE_STOP_SLEEP=2 \
  bash "$CANARY" >"$D/out" 2>&1 &
pid=$!
sleep 1; kill -TERM "$pid" 2>/dev/null || true
rc=0; wait "$pid" || rc=$?
echo "case term: exit $rc"
check "nonzero on SIGTERM" "$([ "$rc" -ne 0 ]; echo $?)"
check "restored after SIGTERM" "$(has_ours "$(cat "$D/setting")"; echo $?)"

echo ""
echo "selftest: $pass passed, $failed failed"
[ "$failed" -eq 0 ]
