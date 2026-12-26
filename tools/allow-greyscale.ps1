# Lets Dimmer turn the screen grey through Android's colour correction. Needed once per phone.
# Usage: powershell -ExecutionPolicy Bypass -File tools\allow-greyscale.ps1

$app = 'app.dimmer'
$permission = 'android.permission.WRITE_SECURE_SETTINGS'

function Stop-WithMessage([string]$message) {
    Write-Host $message
    exit 1
}

$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
if (-not (Test-Path $adb)) {
    $found = Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($null -eq $found) { Stop-WithMessage 'adb was not found. Install SDK Platform-Tools from Google and add its folder to PATH.' }
    $adb = $found.Source
}

# Each line is a serial number and a state, such as "device" or "unauthorized".
$listed = @(& $adb devices | ForEach-Object {
    if ($_ -match '^(\S+)\t(.+)$') { [pscustomobject]@{ Serial = $Matches[1]; State = $Matches[2].Trim() } }
})
if ($LASTEXITCODE -ne 0) { Stop-WithMessage 'adb could not list the connected phones.' }

$phones = @($listed | Where-Object {
    $_.Serial -notlike 'emulator-*' -and
    -not ($_.State -eq 'device' -and (& $adb -s $_.Serial shell getprop ro.kernel.qemu) -eq '1')
})
if ($phones.Count -eq 0) { Stop-WithMessage 'No phone found. Connect it with a USB cable and turn on USB debugging in Developer options.' }
if ($phones.Count -gt 1) { Stop-WithMessage 'More than one phone is connected. Leave only the one you want to use.' }

$phone = $phones[0]
if ($phone.State -eq 'unauthorized') { Stop-WithMessage 'The phone has not allowed this computer yet. Unlock it, accept the question about USB debugging, and run this again.' }
if ($phone.State -ne 'device') { Stop-WithMessage "The phone is not ready (adb says: $($phone.State)). Reconnect the cable and run this again." }

if (-not (& $adb -s $phone.Serial shell pm path $app)) { Stop-WithMessage 'Dimmer is not installed on this phone.' }

& $adb -s $phone.Serial shell pm grant $app $permission

$granted = & $adb -s $phone.Serial shell dumpsys package $app | Select-String -SimpleMatch "${permission}: granted=true"
if (-not $granted) { Stop-WithMessage 'The phone did not give Dimmer the permission. Any message from the phone is shown above.' }

Write-Host 'Done. Dimmer can now turn the screen grey. Open Dimmer once, then you can turn USB debugging off.'
