#!/system/bin/sh

# Best-effort, bounded diagnostics; init starts this asynchronously.
exec 2>/dev/null
umask 077
trap 'exit 0' HUP INT TERM

log_dir=/metadata/boot_debug
[ -d "$log_dir" ] || exit 0

# early-init and post-fs can start the oneshot service in the same boot.
# Rotate only once per kernel boot, leaving OTA and vold metadata untouched.
boot_id=$(cat /proc/sys/kernel/random/boot_id) || exit 0
[ -n "$boot_id" ] || exit 0
if [ "$boot_id" != "$(cat "$log_dir/.boot_id")" ]; then
    for log in kmsg state logcat; do
        if [ -f "$log_dir/$log.log" ]; then
            mv -f "$log_dir/$log.log" "$log_dir/$log.prev.log" || :
        fi
    done
    printf '%s\n' "$boot_id" > "$log_dir/.boot_id" || exit 0
fi

flush_logs() {
    timeout 2 dmesg | tail -c 524288 > "$log_dir/kmsg.log" || :
    sync || :

    {
        printf 'Timestamp: '
        date -u '+%Y-%m-%dT%H:%M:%SZ' || :
        printf '\nUptime:\n'
        cat /proc/uptime || :
        printf '\nBoot/init/USB/vold/slot/SELinux/ADB properties:\n'
        getprop | grep -Ei 'boot|init|usb|vold|slot|selinux|adb|sys\.boot_completed' || :
        printf '\nMounts:\n'
        cat /proc/mounts || :
        printf '\nBlock mapper:\n'
        ls -la /dev/block/mapper || :
        printf '\nProcesses:\n'
        ps -A || :
    } > "$log_dir/state.log" || :
    sync || :

    if timeout 1 logcat -d -b all -t 1 >/dev/null 2>&1; then
        timeout 2 logcat -d -b all -v threadtime -t 1500 |
            tail -c 1048576 > "$log_dir/logcat.log" || :
        sync || :
    fi
}

read -r uptime rest < /proc/uptime || exit 0
started=${uptime%%.*}
deadline=$((started + 90))
while :; do
    read -r uptime rest < /proc/uptime || break
    now=${uptime%%.*}
    [ "$now" -lt "$deadline" ] || break
    flush_logs
    if [ "$(getprop sys.boot_completed)" = 1 ]; then
        flush_logs
        exit 0
    fi
    read -r uptime rest < /proc/uptime || break
    now=${uptime%%.*}
    remaining=$((deadline - now))
    [ "$remaining" -gt 0 ] || break
    delay=3
    [ "$remaining" -ge "$delay" ] || delay=$remaining
    sleep "$delay" || break
done
exit 0
