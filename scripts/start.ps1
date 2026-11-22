param([switch]$Build)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'process.ps1')
$root = Split-Path -Parent $PSScriptRoot
$sessionDir = Join-Path $root '.runtime'
$sessionFile = Join-Path $sessionDir 'session.json'
$jar = Join-Path $root 'backend/target/test-ide-0.1.0.jar'
$frontend = Join-Path $root 'frontend/dist/browser'
$services = @(
    @{ Profile = 'permission'; Port = 8081; Health = '/roles' }
    @{ Profile = 'document'; Port = 8080; Health = '/documents/search'; Method = 'POST' }
    @{ Profile = 'engine'; Port = 8090; Health = '/api/projects' }
)

if (Test-Path -LiteralPath $sessionFile) { & (Join-Path $PSScriptRoot 'stop.ps1') }
foreach ($service in $services) {
    if (Get-PortListener $service.Port) {
        throw "Port $($service.Port) ist bereits belegt."
    }
}

if ($Build -or -not (Test-Path -LiteralPath $jar)) {
    & mvn.cmd -f (Join-Path $root 'backend/pom.xml') package
    if ($LASTEXITCODE -ne 0) { throw 'Der Backend-Build ist fehlgeschlagen.' }
}
if ($Build -or -not (Test-Path -LiteralPath (Join-Path $frontend 'index.html'))) {
    Push-Location (Join-Path $root 'frontend')
    try {
        & npm.cmd ci --no-audit --no-fund
        if ($LASTEXITCODE -ne 0) { throw 'Frontend-Abhängigkeiten fehlen.' }
        & npm.cmd run build
        if ($LASTEXITCODE -ne 0) { throw 'Der Frontend-Build ist fehlgeschlagen.' }
    } finally { Pop-Location }
}

$javaSettings = cmd /d /c "java -XshowSettings:properties -version 2>&1"
$javaProperty = $javaSettings | Select-String '^\s*java\.home\s*=\s*(.+)$' | Select-Object -First 1
if (-not $javaProperty) { throw 'Das Java-Installationsverzeichnis konnte nicht ermittelt werden.' }
$javaHome = $javaProperty.Matches[0].Groups[1].Value.Trim()
$java = (Resolve-Path -LiteralPath (Join-Path $javaHome 'bin/java.exe')).Path
$staticUri = ([uri]($frontend + [IO.Path]::DirectorySeparatorChar)).AbsoluteUri
[IO.Directory]::CreateDirectory($sessionDir) | Out-Null
$session = @()
try {
    foreach ($service in $services) {
        $profile = $service.Profile
        $port = $service.Port
        $start = @{
            FilePath = $java
            ArgumentList = @(
                '-jar', ('"{0}"' -f $jar), "--spring.profiles.active=$profile", '--server.address=127.0.0.1',
                "--server.port=$port", "--spring.web.resources.static-locations=$staticUri"
            )
            WorkingDirectory = $root
            WindowStyle = 'Hidden'
            PassThru = $true
            RedirectStandardOutput = Join-Path $sessionDir "$profile.log"
            RedirectStandardError = Join-Path $sessionDir "$profile.err.log"
        }
        $proc = Start-Process @start
        $session += @{ Profile = $profile; Port = $port; Pid = $proc.Id; Started = $proc.StartTime.ToUniversalTime().Ticks.ToString() }
        ConvertTo-Json -InputObject @($session) | Set-Content -LiteralPath $sessionFile -Encoding UTF8
        $deadline = [DateTime]::UtcNow.AddSeconds(35)
        do {
            if ($proc.HasExited) { throw "$profile wurde beendet. Siehe $sessionDir." }
            $curlArgs = @('--fail', '--silent', '--noproxy', '*', '--max-time', '2')
            if ($service.Method) {
                $curlArgs += @('-H', 'X-Role: Administrator', '-H', 'Content-Type: application/json', '--data-binary', '{}')
            }
            & curl.exe @curlArgs "http://127.0.0.1:$port$($service.Health)" | Out-Null
            if ($LASTEXITCODE -eq 0) { break }
            if ([DateTime]::UtcNow -ge $deadline) { throw "$profile wurde nicht bereit. Siehe $sessionDir." }
            Start-Sleep -Milliseconds 400
        } while ($true)
        $listener = (Get-PortListener $port) -contains $proc.Id
        if (-not $listener) { throw "$profile lauscht nicht mit PID $($proc.Id) auf Port $port." }
    }
} catch {
    & (Join-Path $PSScriptRoot 'stop.ps1')
    throw
}
Write-Output 'BAU Test-IDE: http://localhost:8090'

