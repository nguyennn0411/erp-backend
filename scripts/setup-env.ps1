# Generates .env with strong random secrets for local development (Windows PowerShell 5.1+ / 7).
# Usage: powershell -ExecutionPolicy Bypass -File scripts\setup-env.ps1 [-AdminEmail admin@company.vn] [-Force]
param(
    [string]$AdminEmail = "admin@erp.local",
    [switch]$Force
)

$root = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $root ".env"
if ((Test-Path $envFile) -and -not $Force) {
    Write-Host ".env already exists. Use -Force to regenerate (this invalidates encrypted MFA secrets)." -ForegroundColor Yellow
    exit 0
}

function New-Secret([int]$bytes) {
    $buf = New-Object byte[] $bytes
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($buf)
    return $buf
}
function New-Password([int]$bytes = 18) {
    # URL/shell safe base64 + guaranteed digit
    return ([Convert]::ToBase64String((New-Secret $bytes)) -replace '[+/=]', 'x') + '9'
}

$adminPassword = New-Password 12
$content = @"
ERP_DB_NAME=erp
ERP_DB_USER=erp
ERP_DB_PASSWORD=$(New-Password)
ERP_REDIS_PASSWORD=$(New-Password)
ERP_ENCRYPTION_KEY=$([Convert]::ToBase64String((New-Secret 32)))
ERP_BOOTSTRAP_ADMIN_EMAIL=$AdminEmail
ERP_BOOTSTRAP_ADMIN_PASSWORD=$adminPassword
ERP_S3_ACCESS_KEY=erp-minio
ERP_S3_SECRET_KEY=$(New-Password)
ERP_PUBLIC_URL=https://localhost
ERP_SECURE_COOKIES=false
"@
[System.IO.File]::WriteAllText($envFile, $content, (New-Object System.Text.UTF8Encoding $false))
Write-Host "Created $envFile" -ForegroundColor Green
Write-Host "Bootstrap admin: $AdminEmail (initial password is in .env, you must change it on first login)"
