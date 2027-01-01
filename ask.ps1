# Sends one SQL query to the gateway and shows the answer.
# Example: .\ask.ps1 "SELECT region, COUNT(*) FROM store.orders GROUP BY region"
#          .\ask.ps1 "SELECT SUM(amount) FROM store.marketing_spend" -Role support

param(
    [Parameter(Mandatory)] [string] $Sql,
    [string] $Role = 'analyst',
    [string] $Company = 'demo-store'
)

$ErrorActionPreference = 'Stop'
$token = (Get-Content "$PSScriptRoot\.env" | Where-Object { $_ -like 'GATEWAY_API_TOKEN=*' }) -replace '^[^=]+=', ''
$body = @{ companyId = $Company; userId = $env:USERNAME -replace '[^A-Za-z0-9._@-]', '-'; role = $Role
           dataSourceId = 'demo-store-sales'; sql = $Sql } | ConvertTo-Json

Add-Type -AssemblyName System.Net.Http
$client = New-Object Net.Http.HttpClient
$client.DefaultRequestHeaders.Add('Authorization', "Bearer $token")
$content = New-Object Net.Http.StringContent($body, [Text.Encoding]::UTF8, 'application/json')
$response = $client.PostAsync('http://127.0.0.1:8081/v1/queries', $content).Result
$answer = [Text.Encoding]::UTF8.GetString($response.Content.ReadAsByteArrayAsync().Result) | ConvertFrom-Json

if ($answer.status -ne 'OK') {
    Write-Host "$($answer.status) ($($answer.reason)): $($answer.message)" -ForegroundColor Yellow
    exit 1
}
$answer.rows | ForEach-Object {
    $row = [ordered]@{}
    for ($i = 0; $i -lt $answer.columns.Count; $i++) { $row[$answer.columns[$i].name] = $_[$i] }
    [pscustomobject] $row
} | Format-Table -AutoSize
Write-Host "$($answer.rowCount) row(s) in $($answer.durationMs) ms$(if ($answer.truncated) { ', cut off at the limit' })"
