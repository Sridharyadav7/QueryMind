# Starts the demo store and the query gateway. Needs Docker Desktop to be running.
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

if (-not (Test-Path .env)) {
    $lines = 'STORE_DB_ADMIN_PASSWORD', 'STORE_DB_READER_PASSWORD', 'GATEWAY_DB_OWNER_PASSWORD',
             'GATEWAY_DB_APP_PASSWORD', 'GATEWAY_API_TOKEN' | ForEach-Object { "$_=$(New-Secret 24)" }
    $lines += "GATEWAY_MASTER_KEY=$(New-Secret 32 -Base64)"
    [IO.File]::WriteAllLines("$PSScriptRoot\.env", $lines)
    Write-Host 'Created .env with new random passwords.'
}

docker compose up --build --detach --wait gateway
if ($LASTEXITCODE -ne 0) {
    Write-Host 'Something did not start. See what happened with: docker compose logs'
    exit 1
}
Write-Host 'Ready. Try: .\ask.ps1 "SELECT COUNT(*) FROM store.orders"'
