# Asks QueryMind a business question and shows the report.
# Example: .\investigate.ps1 "Why did revenue fall in December?"
#          .\investigate.ps1 "Why did revenue fall in December?" -ShowQueries

param(
    [Parameter(Mandatory)] [string] $Question,
    [string] $Role = 'analyst',
    [string] $Company = 'demo-store',
    [switch] $ShowQueries
)

$ErrorActionPreference = 'Stop'
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch { } # shows the rupee sign
$token = (Get-Content "$PSScriptRoot\.env" | Where-Object { $_ -like 'BACKEND_API_TOKEN=*' }) -replace '^[^=]+=', ''

Add-Type -AssemblyName System.Net.Http
$client = New-Object Net.Http.HttpClient
$client.DefaultRequestHeaders.Add('Authorization', "Bearer $token")

function Send-Request([string] $Path, $Body) {
    $url = "http://127.0.0.1:8080/v1/investigations$Path"
    try {
        $response = if ($Body) {
            $json = New-Object Net.Http.StringContent(($Body | ConvertTo-Json), [Text.Encoding]::UTF8, 'application/json')
            $client.PostAsync($url, $json).Result
        } else { $client.GetAsync($url).Result }
    } catch { throw 'QueryMind is not running. Start it with .\start.ps1' }
    $text = [Text.Encoding]::UTF8.GetString($response.Content.ReadAsByteArrayAsync().Result)
    if (-not $response.IsSuccessStatusCode) { throw "QueryMind said no ($([int] $response.StatusCode)): $text" }
    if ($text) { $text | ConvertFrom-Json }
}

$id = (Send-Request '' @{ companyId = $Company; userId = $env:USERNAME -replace '[^A-Za-z0-9_@-]', '-'
                          role = $Role; dataSourceId = 'demo-store-sales'; question = $Question }).id
$shown = 0
while ($true) {
    $now = Send-Request "/${id}?companyId=$Company"
    $steps = @($now.steps)
    for (; $shown -lt $steps.Count; $shown++) { Write-Host "  $($steps[$shown])..." -ForegroundColor DarkGray }
    if ($now.status -eq 'DONE') { break }
    if ($now.status -eq 'WAITING_FOR_ANSWER') {
        $answer = Read-Host $now.askPerson
        if ($answer) { Send-Request "/$id/answer" @{ companyId = $Company; answer = $answer } | Out-Null }
    }
    Start-Sleep -Milliseconds 500
}

$report = $now.report
Write-Host "`n$($report.headline)" -ForegroundColor Cyan
Write-Host $report.summary
$labels = @{ SUPPORTED = 'Supported'; RULED_OUT = 'Ruled out'; NOT_SETTLED = 'Not settled' }
foreach ($finding in @($report.findings)) {
    Write-Host "`n[$($labels[$finding.verdict])] $($finding.hypothesis.statement)" -ForegroundColor Yellow
    Write-Host "  $($finding.explanation)"
    if ($finding.note) { Write-Host "  Note: $($finding.note)" }
    Write-Host "  Evidence: $($finding.evidence -join ', ')" -ForegroundColor DarkGray
}
if ($report.unfinished) { Write-Host "`nNot finished:"; $report.unfinished | ForEach-Object { Write-Host "  - $_" } }
if ($report.assumptions) { Write-Host "`nAssumptions:"; $report.assumptions | ForEach-Object { Write-Host "  - $_" } }
if ($ShowQueries) {
    Write-Host "`nQueries:"
    foreach ($e in @($report.evidence)) { Write-Host "  $($e.id): $($e.purpose)`n    $($e.sql)" -ForegroundColor DarkGray }
}
Write-Host "`nResult: $($report.outcome). Answered by: $($report.ai)." -ForegroundColor DarkGray
