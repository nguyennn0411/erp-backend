# Runs the Spring Boot API locally against docker compose Postgres/Redis, reading secrets from .env.
# Usage: powershell -ExecutionPolicy Bypass -File scripts\dev-api.ps1 [-Port 8080] [-ManagementPort 8081]
param([int]$Port = 8080, [int]$ManagementPort = 8081)
$root = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $root ".env"
if (-not (Test-Path $envFile)) { throw "Missing .env - run scripts\setup-env.ps1 first" }
Get-Content $envFile | Where-Object { $_ -match '^\s*[A-Z0-9_]+=' } | ForEach-Object {
    $name, $value = $_ -split '=', 2
    [Environment]::SetEnvironmentVariable($name.Trim(), $value.Trim(), 'Process')
}
$env:ERP_DB_URL = "jdbc:postgresql://localhost:5432/$env:ERP_DB_NAME"
$env:ERP_SECURE_COOKIES = "false"
$env:ERP_API_DOCS_PUBLIC = "true"
$env:ERP_API_PORT = "$Port"
$env:ERP_MANAGEMENT_PORT = "$ManagementPort"
Set-Location $root
& .\mvnw.cmd -q spring-boot:run
