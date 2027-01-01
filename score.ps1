# Asks QueryMind every question in demo-data\test-questions.json and checks the answers.
# QueryMind must be running; see start.ps1.

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
docker compose run --rm --build --no-deps --quiet-pull score
exit $LASTEXITCODE
