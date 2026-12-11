#!/bin/bash
# Drives the Y1 from the Mac while testing YDJ-1000.
#
#   app/tools/y1.sh keys "ring d2 c"     open the quick menu, move two items, use one
#   app/tools/y1.sh keys "hm d8 c"       Home, 8 rows down, open it
#   app/tools/y1.sh shot /tmp/s.png      screenshot to the Mac
#   app/tools/y1.sh raw "wake d3 c"      the same through the keypad device (see below)
#
# keys sends the whole sequence in one broadcast (one `am` call, about 0.6 s), and the app
# runs it straight into its own key handlers: 30 ms a wheel step, 120 ms after Centre or
# Menu. Nothing goes through the touch ring, so a long run of steps is never read as a
# fast spin. Only a sender with android.permission.DUMP can send it: adb's shell has it,
# apps can't get it. The app must be in front. The script waits until the run is done.
#   d, d12, u, u3   wheel steps         c     Centre        ring   hold Centre (quick menu)
#   m   Menu        hm  hold Menu (Home) p, n  Previous, Next  hp, hn  held
#   hc  hold Centre on the open ring     play  Play/Pause     w500   wait 500 ms
#
# raw writes each press to the keypad device with sendevent, for testing the real input
# path (wheel acceleration, holds, the screen off). Presses are paced from the Mac: 4 or
# more wheel steps inside half a second are a fast spin, so steps go 0.18 s apart (4 steps
# then span 0.54 s) and Centre or Menu 0.2 s. Codes are the key layout's (mtk-kpd.kl):
# 108 DPAD_DOWN (wheel clockwise), 103 DPAD_UP, 232 DPAD_CENTER (Centre), 158 BACK (Menu),
# 116 POWER. raw steps:
#   d, d3, u, u2   one wheel step, or that many
#   c              Centre            m   Menu (back)
#   h<key><secs>   hold, as in hc1.2 or hm0.8
#   ring           hold Centre to open the quick menu
#   sleep<T>       wait T seconds on the Mac before the next step
#   wake           POWER only when the screen is off, so it never puts it out
set -euo pipefail

DEV=${Y1_KEY_DEV:-/dev/input/event0}
ADB=${ADB:-adb}
STEP_GAP=${Y1_STEP_GAP:-0.18}  # between wheel steps: 4 steps span over 0.5 s, so no fast spin
ACT_GAP=${Y1_ACT_GAP:-0.2}     # after Centre or Menu: let the page it opened be ready
PKG=${Y1_PKG:-app.ydj1000}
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

raw() {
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

# one broadcast; the app runs the steps itself (Deck.runKeys)
keys() {
    local step ms=0 n
    for step in $1; do
        case "$step" in
            d|u) ms=$((ms + 30)) ;;
            d*|u*) n=${step:1}
                case "$n" in *[!0-9]*) echo "y1: '$step' takes a count, as in d3" >&2; exit 2 ;; esac
                ms=$((ms + 30 * n)) ;;
            c|m|hm|p|n|hp|hn|play) ms=$((ms + 120)) ;;
            ring|hc) ms=$((ms + 650)) ;;
            w*) n=${step:1}
                case "$n" in ''|*[!0-9]*) echo "y1: '$step' takes milliseconds, as in w500" >&2; exit 2 ;; esac
                ms=$((ms + n)) ;;
            *) echo "y1: unknown step '$step' (d, u, c, ring, hc, m, hm, p, n, hp, hn, play, w<ms>)" >&2; exit 2 ;;
        esac
    done
    local wire; wire=$(printf '%s' "$1" | tr -s ' \t' ',,') # the Y1's am splits an extra at spaces
    $ADB shell "am broadcast -a $PKG.KEYS --es keys $wire" | grep -q 'Broadcast completed' || { echo "y1: the broadcast was not delivered" >&2; exit 1; }
    sleep "$(awk -v ms="$ms" 'BEGIN { printf "%.2f", ms / 1000 + 0.25 }')" # let the run and its last frame finish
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
    raw) shift; raw "$*" ;;
    shot) shot "${2:-}" ;;
    *) sed -n '2,29p' "$0" | sed 's/^# \?//'; exit 2 ;;
esac
