# Starts QueryMind: the demo store, the query gateway, the backend and the AI worker.
# Needs Docker Desktop to be running.
# The first run creates .env with random passwords. Git ignores that file; keep it private.

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

function New-Secret([int] $Bytes, [switch] $Base64) {
    $buffer = New-Object byte[] $Bytes
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    $random.GetBytes($buffer)
    $random.Dispose()
    if ($Base64) { [Convert]::ToBase64String($buffer) }
    else { -join ($buffer | ForEach-Object { $_.ToString('x2') }) }
}

# Adds only what is missing, so passwords from an earlier stage stay as they are.
$lines = @(if (Test-Path .env) { [IO.File]::ReadAllLines("$PSScriptRoot\.env") })
$known = $lines | ForEach-Object { ($_ -split '=', 2)[0] }
$added = foreach ($name in 'STORE_DB_ADMIN_PASSWORD', 'STORE_DB_READER_PASSWORD', 'GATEWAY_DB_OWNER_PASSWORD',
                           'GATEWAY_DB_APP_PASSWORD', 'GATEWAY_API_TOKEN', 'GATEWAY_MASTER_KEY',
                           'BACKEND_DB_OWNER_PASSWORD', 'BACKEND_DB_APP_PASSWORD', 'BACKEND_API_TOKEN') {
    if ($known -notcontains $name) {
        "$name=$(if ($name -eq 'GATEWAY_MASTER_KEY') { New-Secret 32 -Base64 } else { New-Secret 24 })"
    }
}
if ($added) {
    [IO.File]::WriteAllLines("$PSScriptRoot\.env", [string[]] (@($lines) + @($added)))
    Write-Host 'Added new random passwords to .env.'
}

docker compose up --build --detach --wait gateway backend ai-worker
if ($LASTEXITCODE -ne 0) {
    Write-Host 'Something did not start. See what happened with: docker compose logs'
    exit 1
}
Write-Host 'Ready. Try: .\investigate.ps1 "Why did revenue fall in December?"'
