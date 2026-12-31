#!/usr/bin/env bash
# Tests install.sh and kamomemo-clip on a throwaway Mac: it installs the script, allows a new key in
# ~/.ssh/authorized_keys and overwrites the clipboard. GitHub runs it, see .github/workflows/pc.yml.
set -u
[ -n "${CI:-}" ] || { echo "This changes your clipboard and ~/.ssh. Only for a throwaway Mac."; exit 1; }
here=$(cd "$(dirname "$0")" && pwd)
folder=$(mktemp -d)
failures=0
trap 'kill "$(cat "$folder/pid")"; rm -rf "$folder"' EXIT

check() { # name, expected, actual
    if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: expected '$2', got '$3'"; failures=$((failures + 1)); fi
}

ssh-keygen -q -t ed25519 -N '' -C kamomemo-test -f "$folder/key"
ssh-keygen -q -t ed25519 -N '' -f "$folder/host"
cat > "$folder/config" <<END
ListenAddress 127.0.0.1
Port 2299
HostKey $folder/host
PidFile $folder/pid
PasswordAuthentication no
KbdInteractiveAuthentication no
StrictModes no
UsePAM no
END
/usr/sbin/sshd -f "$folder/config" -E "$folder/log"

send() {
    ssh -i "$folder/key" -p 2299 -o BatchMode=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null \
        -o LogLevel=ERROR 127.0.0.1 'touch /tmp/kamomemo-was-here'
}
clipboard() { LC_ALL=en_US.UTF-8 pbpaste; echo x; }

echo n | "$here/install.sh" "$(cat "$folder/key.pub")" > "$folder/no"
check "no key without a yes" 0 "$(grep -c kamomemo-test "$HOME/.ssh/authorized_keys" 2>/dev/null || true)"
echo y | "$here/install.sh" "$(cat "$folder/key.pub")" > "$folder/yes"
cat "$folder/yes"
check "one key after a yes" 1 "$(grep -c kamomemo-test "$HOME/.ssh/authorized_keys")"
"$here/install.sh" "$(cat "$folder/key.pub")" < /dev/null > "$folder/again"
check "never twice" 1 "$(grep -c kamomemo-test "$HOME/.ssh/authorized_keys")"
"$here/install.sh" 'ssh-ed25519 AAAA" command="sh' < /dev/null > /dev/null 2>&1
check "refuses what is not a key" 1 $?

text=$'口座振替🦆 $(id) `id` "\'\\\n二行目\n'
printf %s "$text" | send
check "exit code" 0 $?
check "clipboard" "${text}x" "$(clipboard)"
check "ignores the requested command" no "$([ -e /tmp/kamomemo-was-here ] && echo yes || echo no)"
: | send 2> "$folder/errors"
check "empty text is refused" 1 $?
check "says so" "No text on stdin" "$(cat "$folder/errors")"

if [ "$failures" -gt 0 ]; then
    tail -20 "$folder/log"
    exit 1
fi
echo "All passed"
