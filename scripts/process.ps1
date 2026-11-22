function Get-PortListener([int]$Port) {
    $pattern = '^\s*TCP\s+\S+:' + $Port + '\s+(?:0\.0\.0\.0:0|\[::\]:0)\s+\S+\s+([1-9]\d*)\s*$'
    $lines = & netstat.exe -ano -p tcp
    if ($LASTEXITCODE -ne 0) { throw 'Die TCP-Portliste konnte nicht gelesen werden.' }
    foreach ($line in $lines) {
        if ($line -match $pattern) { [int]$Matches[1] }
    }
}
