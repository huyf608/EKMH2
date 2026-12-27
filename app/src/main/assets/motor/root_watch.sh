#!/system/bin/sh
LOCK=/data/local/tmp/motor_trigger_root.pid
DIR=/data/data/com.ekmhckq.app/files/root_scripts
STATEDIR=/data/local/tmp/motor_trigger_state
PERFFILE=/data/local/tmp/motor_trigger_perf_mode
mkdir -p "$STATEDIR"
echo $$ > /sys/fs/cgroup/cgroup.procs 2>/dev/null
echo $$ > "$LOCK"
ROM=android
if [ -n "$(getprop ro.miui.ui.version.name 2>/dev/null)" ]; then
ROM=miui
else
BRAND=$(getprop ro.product.brand 2>/dev/null)
BRAND=$(printf '%s' "$BRAND" | tr 'A-Z' 'a-z')
case "$BRAND" in
xiaomi|redmi|poco|blackshark) ROM=miui;;
huawei|honor) ROM=huawei;;
oppo|oneplus|realme|oplus) ROM=coloros;;
vivo|iqoo) ROM=originos;;
samsung) ROM=samsung;;
meizu) ROM=flyme;;
zte|nubia|redmagic|myos) ROM=myos;;
asus|rog) ROM=rog;;
infinix|tecno|itel|transsion) ROM=transsion;;
coolpad) ROM=coolpad;;
hisense) ROM=hisense;;
tcl|alcatel) ROM=tcl;;
lenovo|motorola) ROM=lenovo;;
*) ROM=android;;
esac
fi
case "$ROM" in
miui) PERFKEYS="system:game_toolbox_wild_mode";;
samsung) PERFKEYS="global:sem_perf_mode";;
huawei) PERFKEYS="global:performance_mode system:performance_mode global:high_performance_mode system:high_performance_mode global:power_performance_mode system:power_performance_mode";;
coloros) PERFKEYS="global:game_high_performance system:game_high_performance global:game_performance_mode system:game_performance_mode global:performance_mode system:performance_mode global:high_performance_mode system:high_performance_mode global:game_mode system:game_mode";;
originos) PERFKEYS="global:monster_mode system:monster_mode global:game_high_performance system:game_high_performance global:performance_mode system:performance_mode global:high_performance_mode system:high_performance_mode global:game_mode system:game_mode";;
flyme) PERFKEYS="global:performance_mode system:performance_mode global:high_performance_mode system:high_performance_mode global:flyme_perf_mode system:flyme_perf_mode";;
myos) PERFKEYS="global:performance_mode system:performance_mode global:game_mode system:game_mode global:high_performance_mode system:high_performance_mode global:game_high_performance system:game_high_performance";;
rog) PERFKEYS="global:performance_mode system:performance_mode global:high_performance_mode system:high_performance_mode global:game_mode system:game_mode global:rog_performance_mode system:rog_performance_mode";;
transsion) PERFKEYS="global:performance_mode system:performance_mode global:game_mode system:game_mode global:game_high_performance system:game_high_performance global:high_performance_mode system:high_performance_mode";;
coolpad) PERFKEYS="global:performance_mode system:performance_mode global:game_mode system:game_mode global:high_performance_mode system:high_performance_mode";;
hisense) PERFKEYS="global:performance_mode system:performance_mode global:game_mode system:game_mode global:high_performance_mode system:high_performance_mode";;
tcl) PERFKEYS="global:performance_mode system:performance_mode global:game_mode system:game_mode global:high_performance_mode system:high_performance_mode";;
lenovo) PERFKEYS="global:performance_mode system:performance_mode global:high_performance_mode system:high_performance_mode";;
*) PERFKEYS="global:performance_mode system:performance_mode global:high_performance_mode system:high_performance_mode global:game_high_performance system:game_high_performance global:game_performance_mode system:game_performance_mode global:game_mode system:game_mode";;
esac
while true; do
if [ -f /data/data/com.ekmhckq.app/files/root_stop ] || [ ! -f /data/data/com.ekmhckq.app/files/root_watch.sh ]; then
rm -f "$LOCK" "$PERFFILE" /data/local/tmp/motor_trigger_lastpkg /data/data/com.ekmhckq.app/files/root_stop
rm -rf "$STATEDIR"
exit 0
fi
if [ "$(cat /data/data/com.ekmhckq.app/files/motor_enabled 2>/dev/null)" = "0" ]; then
sleep 0.5
continue
fi
PKG=$(dumpsys window 2>/dev/null | grep -m1 -E "mCurrentFocus|mFocusedApp" | sed -E "s#.* u[0-9]+ ([^/]+)/.*#\1#")
if ! printf '%s' "$PKG" | grep -qE '^[A-Za-z0-9._]+$'; then
PKG=$(dumpsys activity activities 2>/dev/null | grep -m1 -E "mResumedActivity|ResumedActivity" | sed -nE 's#.* u[0-9]+ ([^/]+)/.*#\1#p')
fi
TRIG=0
LASTFILE=/data/local/tmp/motor_trigger_lastpkg
LASTPKG=$(cat "$LASTFILE" 2>/dev/null)
if [ -n "$PKG" ] && [ "$PKG" != "$LASTPKG" ]; then
if [ -f "$DIR/$PKG.sh" ]; then sh "$DIR/$PKG.sh" >/dev/null 2>&1; TRIG=1; fi
echo "$PKG" > "$LASTFILE"
fi
APPPID=$(pidof com.ekmhckq.app 2>/dev/null); for ap in $APPPID; do echo $ap > /sys/fs/cgroup/cgroup.procs 2>/dev/null; echo -1000 > /proc/$ap/oom_score_adj 2>/dev/null; done;
for f in "$DIR"/*.sh; do
[ -e "$f" ] || continue
T=$(basename "$f" .sh)
if [ "$T" = "$PKG" ]; then
STATE="$STATEDIR/$T"
OLD=$(cat "$STATE" 2>/dev/null)
LINE=$(dumpsys activity recents 2>/dev/null | grep -E "Recent #[0-9]+: Task.* A=[0-9]+:$T[ }]" | head -1)
if [ -z "$LINE" ]; then
LINE=$(dumpsys activity activities 2>/dev/null | grep -E "Task\\{.* A=[0-9]+:$T[ }/]" | head -1)
fi
TID=$(printf '%s' "$LINE" | sed -n 's/.*#\([0-9][0-9]*\).*/\1/p')
if [ -n "$TID" ]; then
if [ "$OLD" != "$TID" ] && [ "$TRIG" = "0" ]; then
sh "$f" >/dev/null 2>&1
fi
echo "$TID" > "$STATE"
fi
fi
done
PERF=0
FOUND=0
for spec in $PERFKEYS; do
NS=${spec%%:*}
KEY=${spec#*:}
VAL=$(settings get "$NS" "$KEY" 2>/dev/null | tr -d "\r")
[ -z "$VAL" ] && continue
[ "$VAL" = "null" ] && continue
case "$KEY:$VAL" in
sem_perf_mode:1) PERF=1; FOUND=1; break;;
sem_perf_mode:0|sem_perf_mode:2) PERF=0; FOUND=1; break;;
*:1|*:true|*:on|*:performance|*:high|*:high_performance|*:boost|*:monster|*:wild|*:turbo|*:sport) PERF=1; FOUND=1; break;;
*:0|*:false|*:off|*:balanced|*:standard|*:normal|*:default|*:optimize|*:optimized|*:battery|*:powersave|*:smart) PERF=0; FOUND=1; break;;
esac
done
if [ "$FOUND" = "0" ] && [ -n "$PKG" ]; then
GM=$(cmd game list-modes "$PKG" 2>/dev/null | head -1)
case "$GM" in
*"current mode: performance"*) PERF=1; FOUND=1;;
*"current mode: standard"*|*"current mode: battery"*|*"current mode: custom"*|*"current mode: unsupported"*) PERF=0; FOUND=1;;
esac
fi
if [ "$FOUND" = "0" ]; then
for d in /sys/devices/system/cpu/cpu[0-9]*/cpufreq; do
[ -d "$d" ] || continue
GOV=$(cat "$d/scaling_governor" 2>/dev/null)
case "$GOV" in *performance*) PERF=1 ;; esac
MAXF=$(cat "$d/scaling_max_freq" 2>/dev/null)
HWF=$(cat "$d/cpuinfo_max_freq" 2>/dev/null)
if [ -n "$MAXF" ] && [ -n "$HWF" ] && [ "$HWF" -gt 0 ] && [ "$MAXF" -ge $((HWF * 98 / 100)) ]; then PERF=1; fi
done
fi
OLDPERF=$(cat "$PERFFILE" 2>/dev/null)
if [ -n "$OLDPERF" ] && [ "$PERF" = "1" ] && [ "$OLDPERF" != "1" ]; then
PS="$DIR/$PKG.sh"
if [ -f "$PS" ]; then sh "$PS" >/dev/null 2>&1; else /system/bin/am start-foreground-service -n com.ekmhckq.app/.MotorOverlayService --ei duration 500 >/dev/null 2>&1; /system/bin/cmd vibrator_manager synced -f oneshot -a 500 255 >/dev/null 2>&1; fi
fi
echo "$PERF" > "$PERFFILE"
sleep 0.5
done
