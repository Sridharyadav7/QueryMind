# Lets real Claude answer instead of the pretend replies, through Claude Code on this computer.
# Keep this window open and ask questions in another one. Press Ctrl+C to go back to pretend replies.
#
# For your own trials only. It uses your Claude plan's normal limits, which your chats share:
# one investigation makes up to 40 calls. Other people need an API key, not your plan.

param([string] $Model = 'sonnet')

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not (Get-Command claude -ErrorAction SilentlyContinue)) { throw 'Claude Code is not installed.' }

$python = "$PSScriptRoot\ai-worker\.venv\Scripts\python.exe"
if (-not (Test-Path $python)) { py -3.12 -m venv ai-worker\.venv }
& $python -m pip install --quiet --disable-pip-version-check -r ai-worker\requirements.txt
if ($LASTEXITCODE -ne 0) { throw 'Could not install the Python packages.' }

# Two workers would share the questions between them, so the pretend one has to stop first.
# Windows PowerShell treats Docker's normal progress messages as errors, so don't stop on them.
$ErrorActionPreference = 'Continue'
docker compose stop ai-worker
$env:AI_MODEL = 'claude-code'
$env:CLAUDE_MODEL = $Model
$env:TEMPORAL_ADDRESS = '127.0.0.1:7233'
Push-Location ai-worker
try { & $python -u -m querymind_ai.worker }
finally {
    Pop-Location
    Remove-Item Env:AI_MODEL, Env:CLAUDE_MODEL, Env:TEMPORAL_ADDRESS
    docker compose start ai-worker
}
