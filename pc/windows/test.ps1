# Tests install.ps1 and kamomemo-clip.ps1 on a throwaway Windows PC: it starts the SSH server, allows
# a new key and overwrites the clipboard. GitHub runs it, see .github/workflows/pc.yml.
$ErrorActionPreference = 'Stop'
if (-not $env:CI) { Write-Host 'This changes your clipboard and SSH keys. Only for a throwaway PC.'; exit 1 }
$folder = Join-Path $env:TEMP "kamomemo-$([guid]::NewGuid())"
$null = New-Item -ItemType Directory $folder
$utf8 = New-Object Text.UTF8Encoding $false
$script:failures = 0

function Check($name, $expected, $actual) {
    if ("$expected" -ceq "$actual") { Write-Host "ok    $name" } else {
        Write-Host "FAIL  ${name}: expected '$expected', got '$actual'"
        $script:failures++
    }
}

# Runs a program with exact bytes on stdin, which PowerShell's own pipes would change.
function Send([string]$program, [string]$arguments, [string]$text) {
    $start = New-Object Diagnostics.ProcessStartInfo $program, $arguments
    $start.UseShellExecute = $false
    $start.RedirectStandardInput = $start.RedirectStandardError = $start.RedirectStandardOutput = $true
    $process = [Diagnostics.Process]::Start($start)
    $errors = $process.StandardError.ReadToEndAsync()
    $output = $process.StandardOutput.ReadToEndAsync()
    $bytes = $utf8.GetBytes($text)
    $written = 'not all of the text was read'
    try {
        if ($process.StandardInput.BaseStream.WriteAsync($bytes, 0, $bytes.Length).Wait(20000)) {
            $process.StandardInput.Close()
            $written = 'all of the text was read'
        }
    } catch {
        # The other side has seen enough and hung up.
    }
    if (-not $process.WaitForExit(20000)) {
        $process.Kill()
        return @{ Code = "none after 20 seconds, $written"; Errors = ''; Output = '' }
    }
    @{ Code = $process.ExitCode; Errors = $errors.Result.Trim(); Output = $output.Result }
}

# What is on the clipboard of the desktop, which this test may not be running on.
function Get-DesktopClipboard {
    $file = Join-Path $folder 'clipboard.txt'
    Remove-Item $file -ErrorAction SilentlyContinue
    $command = "Add-Type -AssemblyName System.Windows.Forms; [IO.File]::WriteAllText('$file.part', [Windows.Forms.Clipboard]::GetText()); Move-Item '$file.part' '$file'"
    $encoded = [Convert]::ToBase64String([Text.Encoding]::Unicode.GetBytes($command))
    $action = New-ScheduledTaskAction -Execute powershell.exe -Argument "-NoProfile -EncodedCommand $encoded"
    $principal = New-ScheduledTaskPrincipal -UserId ([Security.Principal.WindowsIdentity]::GetCurrent().Name) -LogonType Interactive
    $null = Register-ScheduledTask -TaskName KamoMemoTest -Action $action -Principal $principal -Force
    Start-ScheduledTask KamoMemoTest
    foreach ($i in 1..100) { if (Test-Path $file) { break }; Start-Sleep -Milliseconds 100 }
    if (Test-Path $file) { [IO.File]::ReadAllText($file) } else { 'nothing: the desktop did not answer' }
}

Write-Host "User $(whoami), session $((Get-Process -Id $PID).SessionId), $((Get-CimInstance Win32_OperatingSystem).Caption)"
ssh-keygen -q -t ed25519 -N '""' -C kamomemo-test -f "$folder\key"
if (-not (Test-Path "$folder\key")) { ssh-keygen -q -t ed25519 -N '' -C kamomemo-test -f "$folder\key" }
$public = (Get-Content "$folder\key.pub").Trim()
if (-not (Get-Service sshd -ErrorAction SilentlyContinue)) { $null = Add-WindowsCapability -Online -Name OpenSSH.Server~~~~0.0.1.0 }
Start-Service sshd

$keys = "$env:ProgramData\ssh\administrators_authorized_keys"
$install = "-NoProfile -ExecutionPolicy Bypass -File `"$PSScriptRoot\install.ps1`" $public"
function Count-Keys { if (Test-Path $keys) { @(Get-Content $keys | Select-String kamomemo-test).Count } else { 0 } }
$null = Send powershell.exe $install "n`n"
Check 'no key without a yes' 0 (Count-Keys)
$result = Send powershell.exe $install "y`n"
Write-Host $result.Output $result.Errors
Check 'one key after a yes' 1 (Count-Keys)
$null = Send powershell.exe $install ''
Check 'never twice' 1 (Count-Keys)
Check 'refuses what is not a key' 1 (Send powershell.exe "-NoProfile -ExecutionPolicy Bypass -File `"$PSScriptRoot\install.ps1`" ssh-rsa AAAA" '').Code

$ssh = "-i `"$folder\key`" -o BatchMode=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=NUL -o LogLevel=ERROR $([Environment]::UserName)@127.0.0.1 `"echo here > $folder\was-here`""
# "kouza furikae" in kanji and a duck, written so that this file stays ASCII.
$text = "$([char]0x53E3)$([char]0x5EA7)$([char]0x632F)$([char]0x66FF)$([char]::ConvertFromUtf32(0x1F986)) `$(id) %PATH% `"'\`nline two`n"
foreach ($i in 1..3) {
    $time = Measure-Command { $result = Send ssh.exe $ssh $text }
    Write-Host "Took $([int]$time.TotalMilliseconds) ms"
}
Check 'exit code' 0 $result.Code
Check 'no errors' '' $result.Errors
Check 'clipboard' $text (Get-DesktopClipboard)
Check 'ignores the requested command' $false (Test-Path "$folder\was-here")
foreach ($size in 1000, 10000, 60000, 100000, 300000) {
    $sample = 'a' * $size
    $direct = (Send powershell.exe "-NoProfile -NonInteractive -ExecutionPolicy Bypass -File `"$env:LOCALAPPDATA\KamoMemo\kamomemo-clip.ps1`"" $sample)
    Write-Host "DEBUG $size direct: $($direct.Code) $($direct.Errors) clipboard $((Get-DesktopClipboard).Length)"
    $direct = Send ssh.exe $ssh $sample
    Write-Host "DEBUG $size ssh: $($direct.Code) $($direct.Errors) clipboard $((Get-DesktopClipboard).Length)"
}
$large = 'KamoMemo ' * 100000
Check 'large text' 0 (Send ssh.exe $ssh $large).Code
Check 'arrives whole' $large.Length (Get-DesktopClipboard).Length
$result = Send ssh.exe $ssh ''
Check 'empty text is refused' 1 $result.Code
Check 'says so' 'No text on stdin' $result.Errors
Check 'too much text is refused' 1 (Send ssh.exe $ssh ('a' * 1048577)).Code

if ($script:failures) { exit 1 }
Write-Host 'All passed'
