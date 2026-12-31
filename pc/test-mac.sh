#!/usr/bin/env bash
# Tests install.sh and kamomemo-clip on a throwaway Mac with Remote Login on: it installs the script,
# allows a new key in ~/.ssh/authorized_keys and overwrites the clipboard. GitHub runs it, see
# .github/workflows/pc.yml.
#
# It goes through the Mac's own SSH server, because that one connects a session to the desktop.
set -u
[ -n "${CI:-}" ] || { echo "This changes your clipboard and ~/.ssh. Only for a throwaway Mac."; exit 1; }
here=$(cd "$(dirname "$0")" && pwd)
folder=$(mktemp -d)
failures=0
trap 'rm -rf "$folder"' EXIT

check() { # name, expected, actual
    if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: expected '$2', got '$3'"; failures=$((failures + 1)); fi
}

ssh-keygen -q -t ed25519 -N '' -C kamomemo-test -f "$folder/key"

send() {
    ssh -i "$folder/key" -o BatchMode=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null \
        -o LogLevel=ERROR 127.0.0.1 'touch /tmp/kamomemo-was-here'
}
keys() { cat "$HOME"/.ssh/authorized_keys* 2>/dev/null | grep -c kamomemo-test; }
clipboard() { LC_ALL=en_US.UTF-8 pbpaste; echo x; }

echo n | "$here/install.sh" "$(cat "$folder/key.pub")" > "$folder/no"
check "no key without a yes" 0 "$(keys)"
echo y | "$here/install.sh" "$(cat "$folder/key.pub")" > "$folder/yes"
cat "$folder/yes"
check "one key after a yes" 1 "$(keys)"
"$here/install.sh" "$(cat "$folder/key.pub")" < /dev/null > "$folder/again"
check "never twice" 1 "$(keys)"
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
    echo "Without SSH:"
    echo direct | pbcopy
    echo "pbcopy $?, pbpaste: $(pbpaste)"
    launchctl managername
    stat -f 'Logged in: %Su' /dev/console
    exit 1
fi
echo "All passed"
