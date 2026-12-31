#!/usr/bin/env bash
# Sets up this Linux PC or Mac for KamoMemo. Windows has windows/install.ps1.
#
#     pc/install.sh                               install the clipboard script, check the rest
#     pc/install.sh "ssh-ed25519 AAAA... name"    also allow the phone's key, after asking
#
# Copies kamomemo-clip to ~/.local/bin. Changes ~/.ssh/authorized_keys only if you say yes, and
# never changes the SSH server's configuration.

set -eu
here=$(cd "$(dirname "$0")" && pwd)
target=$HOME/.local/bin/kamomemo-clip
keys=$HOME/.ssh/authorized_keys
mac=
[ "$(uname)" = Darwin ] && mac=yes

say() { printf '\n%s\n' "$*"; }

mkdir -p "$(dirname "$target")"
install -m 755 "$here/kamomemo-clip" "$target"
say "Installed $target"

if [ -n "$mac" ]; then
    :
elif [ -n "${WAYLAND_DISPLAY:-}" ]; then
    echo "This is a Wayland session."
    command -v wl-copy >/dev/null || echo "  Missing wl-copy. Run: sudo pacman -S wl-clipboard"
elif [ -n "${DISPLAY:-}" ]; then
    echo "This is an X11 session."
    command -v xclip >/dev/null || echo "  Missing xclip. Run: sudo pacman -S xclip"
else
    echo "Run this from a terminal on the desktop to check for wl-copy or xclip."
fi

if [ "$#" -gt 0 ]; then
    key=$*
    pattern='^ssh-ed25519 [A-Za-z0-9+/]+=*( [A-Za-z0-9@._-]+)?$'
    if ! [[ $key =~ $pattern ]]; then
        echo "That does not look like the public key from the app. It starts with: ssh-ed25519 AAAA" >&2
        exit 1
    fi
    line="restrict,command=\"$target\" $key"
    body=$(cut -d ' ' -f 2 <<<"$key")
    if [ -f "$keys" ] && grep -qF "$body" "$keys"; then
        say "This key is already in $keys. Left as it is:"
        grep -F "$body" "$keys"
    else
        say "This line lets the phone run the clipboard script and nothing else:"
        echo "$line"
        read -rp "Add it to $keys? [y/N] " answer
        if [[ $answer == [yY]* ]]; then
            mkdir -p "$HOME/.ssh"
            chmod 700 "$HOME/.ssh"
            # The file may lack a newline at its end, which would join two keys.
            if [ -s "$keys" ] && [ -n "$(tail -c 1 "$keys")" ]; then echo >>"$keys"; fi
            echo "$line" >>"$keys"
            chmod 600 "$keys"
            echo "Added. To undo, delete that line."
        else
            echo "Not added."
        fi
    fi
fi

running() {
    if [ -n "$mac" ]; then
        nc -z 127.0.0.1 22 >/dev/null 2>&1
    else
        [ "$(systemctl is-active sshd 2>/dev/null)" = active ] || [ "$(systemctl is-active sshd.socket 2>/dev/null)" = active ]
    fi
}

addresses() {
    if [ -n "$mac" ]; then
        ifconfig | awk '$1 == "inet" && $2 !~ /^127\./ {printf "%s ", $2}'
    else
        ip -4 -o addr show scope global 2>/dev/null | awk '{sub("/.*", "", $4); printf "%s ", $4}'
    fi
}

if running; then
    say "The SSH server is running."
elif [ -n "$mac" ]; then
    say "The SSH server is not running. Turn on Remote Login in System Settings, General, Sharing."
else
    say "The SSH server is not running. To start it now and at every boot:"
    echo "  sudo systemctl enable --now sshd"
fi

echo "In the app's settings, enter"
echo "  user: $(id -un)"
echo "  host: one of $(addresses)"
echo "On the first connection the app shows a fingerprint. It must be one of these:"
for file in /etc/ssh/ssh_host_*_key.pub; do
    [ -r "$file" ] && echo "  $(ssh-keygen -lf "$file" | awk '{print $2, $NF}')"
done
exit 0
