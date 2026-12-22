# =============================================================================
# monitor-logs.ps1
# Dev tool for the Village Labor NeoForge mod. Watches the game's latest.log
# in real time and saves each Minecraft session to a timestamped file under
# "Test Logs/". Handles NeoForge's double-launch on first start by merging
# the relaunch into the same session file. Run once before launching the game;
# leave it open in a terminal while testing.
# =============================================================================
#
# Activation -- paste in any PowerShell window: & "<absolute path of this file (monitor-logs.ps1) remove the <> too>"

$root      = Split-Path $PSScriptRoot -Parent
$logSource = Join-Path $root "run\client\logs\latest.log"
$logDest   = Join-Path $root "Test Logs"

if (!(Test-Path $logDest)) { New-Item -ItemType Directory -Path $logDest | Out-Null }

Write-Host "[LogMonitor] Watching : $logSource"
Write-Host "[LogMonitor] Saving to: $logDest"
Write-Host "[LogMonitor] Running. Ctrl+C to stop."

$lastSize     = -1
$sessionFile  = $null
$sessionStart = $null
$firstCheck   = $true   # on startup, skip any stale latest.log so we don't create a phantom session

while ($true) {
    Start-Sleep -Seconds 2

    if (!(Test-Path $logSource)) {
        $lastSize     = -1
        $sessionFile  = $null
        $sessionStart = $null
        $firstCheck   = $false   # file was absent; next appearance = real new MC launch
        continue
    }

    $currentSize = (Get-Item $logSource).Length

    # First check after startup: if latest.log already exists from a previous run,
    # just record its current size as baseline — do NOT create a phantom session.
    if ($firstCheck) {
        $firstCheck = $false
        $lastSize   = $currentSize
        Write-Host "[LogMonitor] Baseline: $currentSize bytes (existing stale log -- waiting for new MC launch)"
        continue
    }

    # File shrank OR file appeared after being absent = Minecraft started a new session
    $isNewLaunch = ($currentSize -lt $lastSize) -or ($lastSize -eq -1)

    if ($isNewLaunch) {
        $now = Get-Date

        # NeoForge restarts itself within ~5s after first launch -- merge into the same file
        # Use a 20s window to reliably catch the relaunch before declaring a new session
        $isRelaunch = ($null -ne $sessionStart) -and (($now - $sessionStart).TotalSeconds -lt 20)

        if ($isRelaunch) {
            Add-Content -Path $sessionFile -Value "" -Encoding UTF8
            Add-Content -Path $sessionFile -Value "--- NeoForge relaunch at $($now.ToString('HH:mm:ss')) ---" -Encoding UTF8
            Add-Content -Path $sessionFile -Value "" -Encoding UTF8
            Write-Host "[LogMonitor] Relaunch detected -- merged into existing file"
        } else {
            $ts          = $now.ToString("yyyy-MM-dd_HH-mm-ss")
            $sessionFile = Join-Path $logDest "run-$ts.log"
            $line        = "=" * 80
            Add-Content -Path $sessionFile -Value $line                                              -Encoding UTF8
            Add-Content -Path $sessionFile -Value "  Village Labor - Test Session Log"               -Encoding UTF8
            Add-Content -Path $sessionFile -Value "  Date : $($now.ToString('dddd, MMMM d, yyyy'))"  -Encoding UTF8
            Add-Content -Path $sessionFile -Value "  Time : $($now.ToString('HH:mm:ss'))"            -Encoding UTF8
            Add-Content -Path $sessionFile -Value "  File : run-$ts.log"                             -Encoding UTF8
            Add-Content -Path $sessionFile -Value "  Mod  : village_labor | NeoForge 26.1.2.71 | MC 26.1.2" -Encoding UTF8
            Add-Content -Path $sessionFile -Value $line                                              -Encoding UTF8
            Add-Content -Path $sessionFile -Value ""                                                 -Encoding UTF8
            Write-Host "[LogMonitor] New session -> run-$ts.log"
        }

        $sessionStart = $now
        $lastSize     = 0
    }

    # Stream new bytes from latest.log into the session file
    if ($null -ne $sessionFile -and $currentSize -gt $lastSize) {
        try {
            $fs     = [System.IO.File]::Open($logSource, 'Open', 'Read', 'ReadWrite')
            $reader = New-Object System.IO.StreamReader($fs)
            [void]$reader.BaseStream.Seek($lastSize, 'Begin')
            $chunk  = $reader.ReadToEnd()
            $reader.Close()
            $fs.Close()
            if ($chunk.Length -gt 0) {
                Add-Content -Path $sessionFile -Value $chunk -NoNewline -Encoding UTF8
            }
        } catch {
            # Minecraft has the file locked — will retry next tick
        }
    }

    $lastSize = $currentSize
}
