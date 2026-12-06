param([ValidateRange(1,65535)][int]$Port = 8000)
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath $PSScriptRoot
$oldEngine = $env:DB_ENGINE
try {
    if (-not (Test-Path -LiteralPath '.venv\Scripts\python.exe')) {
        python -m venv .venv
        if ($LASTEXITCODE -ne 0) { throw 'Nepodarilo se vytvorit .venv.' }
    }
    $py = '.\.venv\Scripts\python.exe'
    & $py -B -c "import fastapi, uvicorn, pymysql, tzdata" 2>$null
    if ($LASTEXITCODE -ne 0) {
        & $py -m pip install -r backend\requirements.txt
        if ($LASTEXITCODE -ne 0) { throw 'Instalace zavislosti selhala.' }
    }
    $env:DB_ENGINE = 'sqlite'
    & $py -B -m uvicorn main:app --app-dir backend --host 127.0.0.1 --port $Port
    if ($LASTEXITCODE -ne 0) { throw 'API se nepodarilo spustit.' }
} finally {
    $env:DB_ENGINE = $oldEngine
    Pop-Location
}
