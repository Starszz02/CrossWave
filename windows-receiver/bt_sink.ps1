param(
    [ValidateSet("list", "connect")]
    [string]$Action = "list",
    [string]$DeviceId = ""
)

$ErrorActionPreference = "Stop"

Add-Type -AssemblyName System.Runtime.WindowsRuntime
[Windows.Media.Audio.AudioPlaybackConnection, Windows.Media.Audio, ContentType=WindowsRuntime] | Out-Null
[Windows.Devices.Enumeration.DeviceInformation, Windows.Devices.Enumeration, ContentType=WindowsRuntime] | Out-Null

$asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and
    $_.GetParameters().Count -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
})[0]

function Await-WinRtOp {
    param($WinRtTask, [Type]$ResultType)
    $netTask = $asTaskGeneric.MakeGenericMethod($ResultType).Invoke($null, @($WinRtTask))
    $netTask.Wait(-1) | Out-Null
    return $netTask.Result
}

$asTaskAction = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and
    $_.GetParameters().Count -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncAction'
})[0]

function Await-WinRtAction {
    param($WinRtAction)
    $netTask = $asTaskAction.Invoke($null, @($WinRtAction))
    $netTask.Wait(-1) | Out-Null
}

if ($Action -eq "list") {
    $selector = [Windows.Media.Audio.AudioPlaybackConnection]::GetDeviceSelector()
    $op = [Windows.Devices.Enumeration.DeviceInformation]::FindAllAsync($selector)
    $devices = Await-WinRtOp $op ([Windows.Devices.Enumeration.DeviceInformationCollection])
    $result = @()
    foreach ($dev in $devices) {
        $result += [PSCustomObject]@{
            Id = $dev.Id
            Name = $dev.Name
        }
    }
    if ($result.Count -eq 0) {
        Write-Output "[]"
    } else {
        $result | ConvertTo-Json -Compress
    }
    exit 0
}

if ($Action -eq "connect") {
    if ([string]::IsNullOrWhiteSpace($DeviceId)) {
        Write-Error "DeviceId is required for connect."
        exit 1
    }
    $conn = [Windows.Media.Audio.AudioPlaybackConnection]::TryCreateFromId($DeviceId)
    if ($null -eq $conn) {
        Write-Error "Could not create AudioPlaybackConnection. Make sure the phone is paired in Windows Bluetooth settings."
        exit 1
    }
    Await-WinRtAction ($conn.StartAsync())
    $openResult = Await-WinRtOp ($conn.OpenAsync()) ([Windows.Media.Audio.AudioPlaybackConnectionOpenResult])
    if ($openResult.Status -ne [Windows.Media.Audio.AudioPlaybackConnectionOpenResultStatus]::Success) {
        Write-Error ("Bluetooth audio connection failed: " + $openResult.Status)
        $conn.Dispose()
        exit 1
    }
    Write-Output "CONNECTED"
    [Console]::Out.Flush()
    try {
        while ($true) {
            $line = [Console]::In.ReadLine()
            if ($null -eq $line -or $line.Trim().ToLower() -eq "quit") {
                break
            }
        }
    } finally {
        $conn.Dispose()
    }
}
