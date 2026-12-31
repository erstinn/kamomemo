#!/bin/sh
# Starts an SSH server on port 2222 for the iPhone tests, with everything it needs in the folder $1.
# The tests write authorized_keys and the script "clip" into that folder. Meant for a throwaway Mac:
# it puts a kamomemo-clip into the home folder.
set -eu
folder=$1
mkdir -p "$folder" "$HOME/.local/bin"
ssh-keygen -q -t ed25519 -N '' -f "$folder/host_ed25519"
ssh-keygen -lf "$folder/host_ed25519.pub" > "$folder/fingerprint"
printf '#!/bin/sh\nexec sh "%s/clip"\n' "$folder" > "$HOME/.local/bin/kamomemo-clip"
chmod +x "$HOME/.local/bin/kamomemo-clip"
cat > "$folder/sshd_config" <<END
ListenAddress 127.0.0.1
Port 2222
HostKey $folder/host_ed25519
AuthorizedKeysFile $folder/authorized_keys
PidFile $folder/pid
PasswordAuthentication no
KbdInteractiveAuthentication no
StrictModes no
UsePAM no
MaxStartups 100
END
/usr/sbin/sshd -f "$folder/sshd_config" -E "$folder/log"
