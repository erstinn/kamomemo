#!/usr/bin/env bash
# Tests kamomemo-clip against a private X server and a private headless Wayland compositor.
# Needs Xvfb, xclip, xauth, sway and wl-clipboard. Run inside a desktop session, it can find that
# session too and overwrite its clipboard with test text.

set -u
here=$(cd "$(dirname "$0")" && pwd)
script=$here/kamomemo-clip
text=$'口座振替の手続き\n「二行目」 $(touch /tmp/pwned) `id` \'"; rm -rf ~'
root=$(mktemp -d)
pids=()
failures=0

# shellcheck disable=SC2317,SC2329 # Called by the trap.
cleanup() {
    [ "${#pids[@]}" -eq 0 ] || kill "${pids[@]}" 2>/dev/null
    wait 2>/dev/null
    rm -rf "$root"
}
trap cleanup EXIT

check() {
    if [ "$2" = "$3" ]; then echo "ok    $1"; else
        echo "FAIL  $1"
        printf '      expected: %q\n      actual:   %q\n' "$2" "$3"
        failures=$((failures + 1))
    fi
}

wait_for() {
    for _ in $(seq 100); do
        "$@" >/dev/null 2>&1 && return 0
        sleep 0.1
    done
    echo "Timed out waiting for: $*" >&2
    return 1
}

# The script as SSH runs it: no desktop variables at all.
clip() {
    local runtime=$1 path=${2:-$PATH}
    env -i HOME="$root/home" PATH="$path" XDG_RUNTIME_DIR="$runtime" "$script" 2>"$root/stderr"
}

mkdir -p "$root/home" "$root/x11" "$root/wayland" "$root/empty"
chmod 700 "$root"/*

echo "== X11, with an authority file"
Xvfb -displayfd 3 -screen 0 640x480x24 -nolisten tcp -auth "$root/server-auth" 3>"$root/display" 2>/dev/null &
pids+=($!)
wait_for test -s "$root/display"
number=$(cat "$root/display")
xauth -q -f "$root/home/.Xauthority" add ":$number" . "$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')" 2>/dev/null
cp "$root/home/.Xauthority" "$root/server-auth"
kill -HUP "${pids[0]}"
sleep 0.5
printf %s "$text" | clip "$root/x11"
check "exit code" 0 $?
check "clipboard" "$text" "$(DISPLAY=:$number XAUTHORITY=$root/home/.Xauthority timeout 3 xclip -selection clipboard -o)"
check "returns although xclip keeps running" 0 "$(printf %s again | clip "$root/x11" | wc -c)"

echo "== X11, xclip missing"
mkdir "$root/bin"
for tool in env bash id head sed systemctl tr sort uniq awk basename timeout; do
    ln -s "$(command -v "$tool")" "$root/bin/$tool" 2>/dev/null
done
printf %s "$text" | clip "$root/x11" "$root/bin"
check "exit code" 4 $?
check "says what to install" 1 "$(grep -c 'pacman -S xclip' "$root/stderr")"

echo "== Wayland"
XDG_RUNTIME_DIR=$root/wayland WLR_BACKENDS=headless WLR_RENDERER=pixman WLR_LIBINPUT_NO_DEVICES=1 \
    sway -c /dev/null >"$root/sway.log" 2>&1 &
pids+=($!)
wait_for compgen -G "$root/wayland/wayland-?" || tail -5 "$root/sway.log"
display=$(basename "$(compgen -G "$root/wayland/wayland-?")")
paste_wayland() { XDG_RUNTIME_DIR=$root/wayland WAYLAND_DISPLAY=$display timeout 3 wl-paste --no-newline; }
wait_for env XDG_RUNTIME_DIR="$root/wayland" WAYLAND_DISPLAY="$display" timeout 1 wl-copy ready
printf %s "$text" | clip "$root/wayland"
check "exit code" 0 $?
check "clipboard" "$text" "$(paste_wayland)"

echo "== Wayland, wl-copy missing"
printf %s "$text" | clip "$root/wayland" "$root/bin"
check "exit code" 4 $?
check "says what to install" 1 "$(grep -c 'pacman -S wl-clipboard' "$root/stderr")"

echo "== Input"
printf '' | clip "$root/wayland"
check "empty input is refused" 1 $?
head -c 2000000 /dev/zero | tr '\0' a | clip "$root/wayland"
check "oversized input is refused" 1 $?
check "clipboard is unchanged" "$text" "$(paste_wayland)"
SSH_ORIGINAL_COMMAND='echo hacked' env -i SSH_ORIGINAL_COMMAND='touch '"$root"'/hacked' HOME="$root/home" PATH="$PATH" \
    XDG_RUNTIME_DIR="$root/wayland" "$script" ignored-argument <<<"$text"
check "the requested command is ignored" no "$([ -e "$root/hacked" ] && echo yes || echo no)"
printf 'trailing newlines\n\n' | clip "$root/wayland"
check "newlines at the end survive" "$(printf 'trailing newlines\n\n' | od -c)" "$(paste_wayland | od -c)"

echo "== No desktop"
kill "${pids[@]}"; wait "${pids[@]}" 2>/dev/null
if compgen -G '/tmp/.X11-unix/X*' >/dev/null || cat /proc/[0-9]*/environ 2>/dev/null | tr '\0' '\n' | grep -q '^DISPLAY='; then
    echo "skip  another X session is running on this computer"
else
    printf %s "$text" | clip "$root/empty"
    check "exit code" 3 $?
fi

echo
[ "$failures" -eq 0 ] && echo "All passed" || echo "$failures failed"
exit "$((failures > 0))"
