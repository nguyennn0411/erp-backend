# PostgreSQL logical backup (custom format) into infrastructure/backup/. Usage: powershell -File infrastructure\backup\backup.ps1
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
docker compose exec -T postgres sh -c "pg_dump -U `$POSTGRES_USER -d `$POSTGRES_DB -Fc -f /backup/erp-$stamp.dump"
if ($LASTEXITCODE -ne 0) { throw "backup failed" }
Write-Host "Backup written: infrastructure/backup/erp-$stamp.dump (store it together with ERP_ENCRYPTION_KEY)"
