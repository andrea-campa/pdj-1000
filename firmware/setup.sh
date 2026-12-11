# Runs on the Y1, started by init as the "system" user (see build.py for the services).
#   first   turns the stock player, unused apps and Android's clicks off, once after a flash or a wipe
#   stock   turns the stock player back on:   adb shell setprop debug.y1stock 1
#   nostock turns the stock player off again: adb shell setprop debug.y1stock 0

MARK=/data/system/ydj1000-setup
STOCK=com.innioasis.y1
UNUSED="com.android.protips com.android.dreams.basic com.android.dreams.phototable com.mediatek.appguide.plugin com.mediatek.appwidget.worldclock"

# Android may still be starting, so keep asking until it answers (about two minutes at most).
switch() { # enable|disable package
    n=0
    while [ $n -lt 15 ]; do
        case "$(pm $1 $2 2>&1)" in
            *"new state: $1d"*) return 0 ;;
        esac
        n=$((n + 1))
        sleep 3
    done
    return 1
}

# Android's own click on every wheel step and press. It can still be turned on in Android's settings (Audio profiles).
# The sound profile holds the lasting value, and is copied over the other one each time Android has started.
quiet() {
    n=0
    while [ "$(getprop sys.boot_completed)" != 1 ] && [ $n -lt 60 ]; do
        n=$((n + 1))
        sleep 2
    done
    n=0
    while [ $n -lt 10 ]; do
        sleep 5
        settings put system mtk_audioprofile_general_sound_effects_enabled false
        settings put system sound_effects_enabled 0
        case "$(settings get system mtk_audioprofile_general_sound_effects_enabled)/$(settings get system sound_effects_enabled)" in
            false*/0*) return 0 ;;
        esac
        n=$((n + 1))
    done
    return 1
}

case "$1" in
    first)
        [ -f $MARK ] && exit 0
        switch disable $STOCK || exit 1 # no mark: tried again at the next start
        for p in $UNUSED; do switch disable $p; done
        quiet
        echo done > $MARK
        ;;
    stock) switch enable $STOCK ;;
    nostock) switch disable $STOCK ;;
esac
