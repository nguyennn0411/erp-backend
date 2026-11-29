# Restores a dump into the running postgres container (DESTRUCTIVE: drops existing objects).
# Usage: powershell -File infrastructure\backup\restore.ps1 -File erp-20260101-120000.dump
param([Parameter(Mandatory = $true)][string]$File)
docker compose exec -T postgres sh -c "pg_restore -U `$POSTGRES_USER -d `$POSTGRES_DB --clean --if-exists /backup/$File"
if ($LASTEXITCODE -ne 0) { throw "restore failed" }
Write-Host "Restored $File"
