# Puts the text on stdin on the clipboard of your Windows desktop.
#
# KamoMemo runs this over SSH, as the forced command of its key. It takes no text as an argument and
# ignores SSH_ORIGINAL_COMMAND, so the phone can only ever hand it text.
#
# Windows runs what comes over SSH apart from the desktop, with a clipboard of its own. So this
# starts the scheduled task that install.ps1 made, which runs this script a second time, with
# -Desktop, where you are logged in. The two talk through a pipe that only your user can open; the
# text is never written to the disk.
#
# Exit codes: 0 copied, 1 bad input or other error, 3 nobody is logged in to the desktop.
param([switch]$Desktop)

$ErrorActionPreference = 'Stop'
$MaxBytes = 1048576
$user = [Security.Principal.WindowsIdentity]::GetCurrent().User
$pipeName = "KamoMemo-$user"
$taskName = "KamoMemo-$([Environment]::UserName)"
$utf8 = New-Object Text.UTF8Encoding $false

if ($Desktop) {
    $pipe = New-Object IO.Pipes.NamedPipeClientStream '.', $pipeName, 'InOut'
    $pipe.Connect(2000)
    $text = (New-Object IO.BinaryReader $pipe, $utf8).ReadString()
    try {
        Add-Type -AssemblyName System.Windows.Forms
        # Tries again for a second when another program is using the clipboard.
        [Windows.Forms.Clipboard]::SetDataObject($text, $true, 10, 100)
        $answer = 'ok'
    } catch {
        $answer = $_.Exception.Message
    }
    (New-Object IO.BinaryWriter $pipe, $utf8).Write($answer)
    $pipe.WaitForPipeDrain()
    exit 0
}

function Fail([int]$code, [string]$message) {
    $bytes = $utf8.GetBytes("$message`n")
    [Console]::OpenStandardError().Write($bytes, 0, $bytes.Length)
    exit $code
}

$stdin = [Console]::OpenStandardInput()
$received = New-Object IO.MemoryStream
$chunk = New-Object byte[] 65536
while (($count = $stdin.Read($chunk, 0, $chunk.Length)) -gt 0 -and $received.Length -le $MaxBytes) {
    $received.Write($chunk, 0, $count)
}
if ($received.Length -gt $MaxBytes) { Fail 1 'The text is larger than 1 MB' }
$text = $utf8.GetString($received.ToArray()).Replace("$([char]0)", '')
if ($text -eq '') { Fail 1 'No text on stdin' }

try {
    $access = New-Object IO.Pipes.PipeSecurity
    $access.AddAccessRule((New-Object IO.Pipes.PipeAccessRule $user, 'FullControl', 'Allow'))
    $pipe = New-Object IO.Pipes.NamedPipeServerStream $pipeName, 'InOut', 1, 'Byte', 'Asynchronous', 0, 0, $access
    $connected = $pipe.WaitForConnectionAsync()
    $scheduler = New-Object -ComObject Schedule.Service
    $scheduler.Connect()
    try {
        $task = $scheduler.GetFolder('\').GetTask($taskName)
    } catch {
        Fail 1 "The task $taskName is missing. Run install.ps1 again."
    }
    $null = $task.Run($null)
    if (-not $connected.Wait(8000)) { Fail 3 "$([Environment]::UserName) is not logged in to the desktop" }
    $writer = New-Object IO.BinaryWriter $pipe, $utf8
    $writer.Write($text)
    $writer.Flush()
    $answer = (New-Object IO.BinaryReader $pipe, $utf8).ReadString()
} catch {
    Fail 1 $_.Exception.Message
}
if ($answer -ne 'ok') { Fail 1 $answer }
exit 0
