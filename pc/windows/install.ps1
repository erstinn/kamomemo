# Sets up this Windows PC for KamoMemo.
#
#     powershell -ExecutionPolicy Bypass -File pc\windows\install.ps1 "ssh-ed25519 AAAA... name"
#
# Copies kamomemo-clip.ps1 to %LOCALAPPDATA%\KamoMemo and makes a scheduled task that runs it on your
# desktop when the phone sends something. Allows the phone's key only if you say yes, and never
# changes the SSH server's configuration. Without a key it installs and checks the rest.
param([Parameter(ValueFromRemainingArguments = $true)][string[]]$Key)

$ErrorActionPreference = 'Stop'
$phoneKey = "$Key".Trim()
$name = [Environment]::UserName
$folder = Join-Path $env:LOCALAPPDATA 'KamoMemo'
$script = Join-Path $folder 'kamomemo-clip.ps1'
$ssh = Join-Path $env:ProgramData 'ssh'

if ($phoneKey -and $phoneKey -cnotmatch '^ssh-ed25519 [A-Za-z0-9+/]+=*( [A-Za-z0-9@._-]+)?$') {
    Write-Host 'That does not look like the public key from the app. It starts with: ssh-ed25519 AAAA'
    exit 1
}

# OpenSSH on Windows reads the keys of all administrators from one file, which only they may change.
$administrator = [bool](whoami /groups | Select-String -SimpleMatch 'S-1-5-32-544')
$me = New-Object Security.Principal.WindowsPrincipal ([Security.Principal.WindowsIdentity]::GetCurrent())
if ($phoneKey -and $administrator -and -not $me.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    Write-Host "$name is an administrator, so Windows keeps the key in a protected file."
    Write-Host 'Open the Terminal with "Run as administrator" and run this again there.'
    exit 1
}
$keys = if ($administrator) { Join-Path $ssh 'administrators_authorized_keys' } else { Join-Path $HOME '.ssh\authorized_keys' }

$null = New-Item -ItemType Directory -Force $folder
Copy-Item (Join-Path $PSScriptRoot 'kamomemo-clip.ps1') $script -Force
$run = "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "
$quoted = "`"$script`""
# conhost --headless keeps a window from flashing up.
$action = New-ScheduledTaskAction -Execute 'conhost.exe' -Argument "--headless $run$quoted -Desktop"
$principal = New-ScheduledTaskPrincipal -UserId ([Security.Principal.WindowsIdentity]::GetCurrent().Name) -LogonType Interactive -RunLevel Limited
$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -MultipleInstances Parallel -ExecutionTimeLimit (New-TimeSpan -Minutes 1)
$null = Register-ScheduledTask -TaskName "KamoMemo-$name" -Action $action -Principal $principal -Settings $settings -Force `
    -Description 'Puts text from the KamoMemo app on your clipboard. Runs only when the phone sends something.'
Write-Host "Installed $script and the scheduled task KamoMemo-$name"

if ($phoneKey) {
    $command = if ($script -match '\s') { $run + '\"' + $script + '\"' } else { $run + $script }
    $line = "restrict,command=`"$command`" $phoneKey"
    $body = $phoneKey.Split(' ')[1]
    $known = if (Test-Path $keys) { @(Get-Content $keys | Where-Object { $_.Contains($body) }) } else { @() }
    Write-Host ''
    if ($known) {
        Write-Host "This key is already in ${keys}. Left as it is:"
        $known | ForEach-Object { Write-Host $_ }
    } else {
        Write-Host 'This line lets the phone run the clipboard script and nothing else:'
        Write-Host $line
        if ((Read-Host "Add it to ${keys}? [y/N]") -like 'y*') {
            $new = -not (Test-Path $keys)
            $null = New-Item -ItemType Directory -Force (Split-Path $keys)
            # The file may lack a newline at its end, which would join two keys.
            $before = if (-not $new -and (Get-Item $keys).Length -gt 0 -and -not [IO.File]::ReadAllText($keys).EndsWith("`n")) { "`r`n" } else { '' }
            [IO.File]::AppendAllText($keys, "$before$line`r`n")
            if ($new -and $administrator) {
                # The SSH server ignores the file if anyone else could change it.
                $null = icacls $keys /inheritance:r /grant '*S-1-5-32-544:F' /grant '*S-1-5-18:F'
            }
            Write-Host 'Added. To undo, delete that line.'
        } else {
            Write-Host 'Not added.'
        }
    }
}

Write-Host ''
$service = Get-Service sshd -ErrorAction SilentlyContinue
if (-not $service) {
    Write-Host 'The SSH server is not installed. In a Terminal opened with "Run as administrator":'
    Write-Host '  Add-WindowsCapability -Online -Name OpenSSH.Server~~~~0.0.1.0'
}
if ($service -and $service.Status -eq 'Running') {
    Write-Host 'The SSH server is running.'
} else {
    if ($service) { Write-Host 'The SSH server is not running. In a Terminal opened with "Run as administrator":' }
    Write-Host '  Set-Service sshd -StartupType Automatic'
    Write-Host '  Start-Service sshd'
}
Write-Host 'If the phone gets no answer, set this network to "Private" in the Windows settings.'

$addresses = Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.PrefixOrigin -in 'Dhcp', 'Manual' } | ForEach-Object IPAddress
Write-Host "In the app's settings, enter"
Write-Host "  user: $name"
Write-Host "  host: one of $addresses"
Write-Host 'On the first connection the app shows a fingerprint. It must be one of these:'
Get-ChildItem (Join-Path $ssh 'ssh_host_*_key.pub') -ErrorAction SilentlyContinue | ForEach-Object {
    $fields = (ssh-keygen -lf $_.FullName) -split ' '
    Write-Host "  $($fields[1]) $($fields[-1])"
}
exit 0
