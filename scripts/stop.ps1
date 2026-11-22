$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'process.ps1')
$root = Split-Path -Parent $PSScriptRoot
$sessionFile = Join-Path $root '.runtime/session.json'
if (-not (Test-Path -LiteralPath $sessionFile -PathType Leaf)) { return }

$services = Get-Content -LiteralPath $sessionFile -Encoding UTF8 -Raw | ConvertFrom-Json
$services = @($services)
[array]::Reverse($services)
foreach ($service in $services) {
    $proc = Get-Process -Id $service.Pid -ErrorAction SilentlyContinue
    if ($proc -and $proc.StartTime.ToUniversalTime().Ticks.ToString() -eq $service.Started) {
        Stop-Process -InputObject $proc
        if (-not $proc.WaitForExit(15000)) { throw "PID $($proc.Id) wurde nicht beendet." }
    }
    $listener = Get-PortListener $service.Port
    if ($listener) { throw "Port $($service.Port) ist weiterhin belegt." }
}
Remove-Item -LiteralPath $sessionFile

