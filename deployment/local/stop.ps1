# Stops the local stack. -Reset also deletes its data (PostgreSQL + DynamoDB volumes); the next start reseeds.
#   .\deployment\local\stop.ps1 [-Reset]
param([switch]$Reset)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if ($Reset) { docker compose down -v } else { docker compose stop }
