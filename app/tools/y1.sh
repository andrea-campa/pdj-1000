#!/bin/bash
# Drives the Y1 from the Mac while testing PDJ-1000.
#
#   app/tools/y1.sh keys "ring d2 c"     open the quick menu, move two items, use one
#   app/tools/y1.sh keys "wake d3 c"     wake the screen if it is off, then 3 wheel steps and Centre
#   app/tools/y1.sh shot /tmp/s.png      screenshot to the Mac
#
# Each press is written straight to the keypad device with sendevent, which is a small
# native binary; `input keyevent` starts a Dalvik VM for every key on this player, about
# 0.6 s each. Presses are then paced from the Mac, because the player needs time between
# them or it does something else:
#   - 4 or more wheel steps inside half a second are a fast spin, and each moves 2 rows
#     (3 after a second), so a burst lands somewhere you did not ask for;
#   - a step sent right behind Centre arrives before the page that Centre opened is ready.
# Wheel steps are 0.2 s apart and Centre or Menu 0.3 s, which keeps a step to one row and
# gives each screen time to appear. Codes are the key layout's (mtk-kpd.kl): 108 DPAD_DOWN
# (wheel clockwise), 103 DPAD_UP, 232 DPAD_CENTER (Centre), 158 BACK (Menu), 116 POWER.
#
# Steps, in one string:
#   d, d3, u, u2   one wheel step, or that many
#   c              Centre            m   Menu (back)
#   h<key><secs>   hold, as in hc1.2 or hm0.8
#   ring           hold Centre to open the quick menu
#   sleep<T>       wait T seconds on the Mac before the next step
#   wake           POWER only when the screen is off, so it never puts it out
set -euo pipefail

DEV=${Y1_KEY_DEV:-/dev/input/event0}
ADB=${ADB:-adb}
STEP_GAP=${Y1_STEP_GAP:-0.2}   # between wheel steps: fewer than 4 per 0.5 s, so no fast spin
ACT_GAP=${Y1_ACT_GAP:-0.3}     # after Centre or Menu: let the page it opened be ready
[[ "$DEV" =~ ^/dev/input/event[0-9]+$ ]] || { echo "y1: Y1_KEY_DEV must be /dev/input/eventN" >&2; exit 2; }
[ -x "$ADB" ] || command -v "$ADB" >/dev/null || { echo "y1: adb not found: $ADB" >&2; exit 2; }

key() {
    case "$1" in
        u|cw) echo 103 ;;
        d|ccw) echo 108 ;;
        c|centre|enter) echo 232 ;;
        m|menu|back) echo 158 ;;
        w|power) echo 116 ;;
        *) echo "y1: unknown key '$1' (u, d, c, m, w, or h<key><seconds>)" >&2; exit 2 ;;
    esac
}

down() { $ADB shell "sendevent $DEV 1 $1 1; sendevent $DEV 0 0 0"; }

up() { $ADB shell "sendevent $DEV 1 $1 0; sendevent $DEV 0 0 0"; }

press() {
    local k; k=$(key "$1")
    $ADB shell "sendevent $DEV 1 $k 1; sendevent $DEV 0 0 0; sendevent $DEV 1 $k 0; sendevent $DEV 0 0 0"
}

wheel() {
    press "$1"
    sleep "$STEP_GAP"
}

# Android 4.2.2 prints mWakefulness on AOSP; the Y1 also prints mScreenOn. If neither is
# readable, assume the screen is on: sending POWER at a lit screen would turn it off.
screen_on() {
    local p
    p=$($ADB shell dumpsys power 2>/dev/null) || return 0
    printf '%s\n' "$p" | grep -q 'mScreenOn=true' && return 0
    printf '%s\n' "$p" | grep -q 'mScreenOn=false' && return 1
    printf '%s\n' "$p" | grep -q 'mWakefulness=Awake' && return 0
    printf '%s\n' "$p" | grep -q 'mWakefulness=' && return 1
    return 0
}

# refuses an unknown step before anything is sent, so a typo cannot half-drive the player
validate() {
    local step k n
    for step in $1; do
        case "$step" in
            sleep*|ring|quick|wake) ;;
            h*) k=${step:1:1}; key "$k" >/dev/null
                case "${step:2}" in ''|*[!0-9.]*|*.*.*|.) echo "y1: '$step' needs seconds, as in hc1.2" >&2; exit 2 ;; esac ;;
            u*|d*) n=${step:1}
                case "$n" in *[!0-9]*) echo "y1: '$step' takes a count, as in d3" >&2; exit 2 ;; esac ;;
            *) key "$step" >/dev/null ;;
        esac
    done
}

keys() {
    local step n k seconds i
    validate "$1"
    for step in $1; do
        case "$step" in
            sleep*) case "${step#sleep}" in ''|*[!0-9.]*|*.*.*|.) echo "y1: '$step' needs seconds, as in sleep1.2" >&2; exit 2 ;; esac; sleep "${step#sleep}" ;;
            ring|quick) down "$(key c)"; sleep 1; up "$(key c)"; sleep "$ACT_GAP" ;;
            wake) if ! screen_on; then press w; sleep "$ACT_GAP"; fi ;;
            h*) n=${step#h}; k=${n:0:1}; seconds=${n:1}
                down "$(key "$k")"; sleep "$seconds"; up "$(key "$k")"; sleep "$ACT_GAP" ;;
            u*|d*) k=${step:0:1}; n=${step:1}
                for ((i = 0; i < ${n:-1}; i++)); do wheel "$k"; done ;;
            *) press "$step"; sleep "$ACT_GAP" ;;
        esac
    done
}

shot() {
    local to=${1:-/tmp/y1.png}
    # adbd on firmware 3.1.2 has no exec-out, so this is the two-step it does support
    $ADB shell screencap -p /data/local/tmp/y1-shot.png && $ADB pull /data/local/tmp/y1-shot.png "$to" >/dev/null
    $ADB shell rm -f /data/local/tmp/y1-shot.png >/dev/null 2>&1 || true
    printf '%s\n' "$to"
}

case "${1:-}" in
    keys) shift; keys "$*" ;;
    shot) shot "${2:-}" ;;
    *) sed -n '2,29p' "$0" | sed 's/^# \?//'; exit 2 ;;
esac
