# One-command local setup for Windows (Docker Desktop): builds from source, starts the stack, seeds demo data.
#   .\deployment\local\start.ps1
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { throw 'Docker is required: https://docs.docker.com/get-docker/' }
docker compose up -d --build
if ($LASTEXITCODE -ne 0) { throw 'docker compose up failed' }
Write-Host 'Waiting for the demo data (first start: a few minutes)...'
$code = docker wait (docker compose ps -aq seed)
if ($code -ne '0') {
  docker compose logs --no-log-prefix seed | Select-Object -Last 30
  throw "Seeding failed (exit $code). Service status: docker compose -f deployment/local/docker-compose.yml ps"
}
docker compose logs --no-log-prefix seed | Select-Object -Last 1
Write-Host ''
Write-Host '  TeamPulse is running:   http://localhost:5173'
Write-Host '  Sign in:                admin@teampulse.local / TeamPulse@2026   (all demo users: README.md)'
Write-Host '  Emails (Mailpit):       http://localhost:8025'
Write-Host '  Stop:   .\deployment\local\stop.ps1          Reset all data:  .\deployment\local\stop.ps1 -Reset'
