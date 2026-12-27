param([string]$Root = (Get-Location).Path)
$ErrorActionPreference = 'Stop'
$Root = [IO.Path]::GetFullPath($Root)
if (-not (Test-Path (Join-Path $Root 'backend\pom.xml'))) {
    if (Test-Path (Join-Path $Root 'pom.xml')) { $Root = Split-Path $Root -Parent }
    else { throw 'Run from repository root or backend.' }
}
$issues = New-Object 'System.Collections.Generic.List[string]'
$backend = Join-Path $Root 'backend'
Push-Location $Root
try {
    $tracked = @(git ls-files)
    if ($LASTEXITCODE -ne 0) { throw 'Not a Git repository.' }
    $candidates = @(git ls-files -c -o --exclude-standard | Sort-Object -Unique)
    $privatePattern = '(?i)(^|/)(?:\.env(?:\..*)?|application-local\.properties|application-.*\.local\.properties|application-secrets\.properties|data|dumps|target|\.venv|venv|pilot-fixtures?[^/]*\.tsv)(?:$|/)|\.(zip|jsonl|log|dump|pem|p12|jks|key)$'
    foreach ($path in $candidates) {
        if ($path -notmatch '(?i)(^|/)\.env\.example$' -and $path -match $privatePattern) {
            $issues.Add("Private or generated path: $path")
        }
    }
    $historyCount = git rev-list --all --count
    if ($LASTEXITCODE -eq 0 -and [int]$historyCount -gt 0) {
        $historicalPrivate = @(git log --all --name-only --pretty=format: | Sort-Object -Unique |
            Where-Object { $_ -notmatch '(?i)(^|/)\.env\.example$' -and $_ -match $privatePattern })
        foreach ($path in $historicalPrivate) { $issues.Add("Private path exists in Git history: $path") }
    }

    # Only print property names, never values even when a credential is detected.
    foreach ($path in $candidates) {
        if ($path -notmatch '(?i)(^|/)application[^/]*\.properties$') { continue }
        $full = Join-Path $Root $path
        if (-not (Test-Path -LiteralPath $full -PathType Leaf)) { continue }
        foreach ($line in [IO.File]::ReadAllLines($full)) {
            if ($line -match '^\s*([^#!\s][^=:]*?)\s*[=:]\s*(.*)$') {
                $name = $Matches[1].Trim()
                $value = $Matches[2].Trim()
                if ($name -match '(?i)(password|passwd|api[._-]?key|access[._-]?token|encrypt.*key|secret)' -and
                    $value -ne '' -and $value -notmatch '^\$\{[A-Za-z0-9_.-]+:?\}$') {
                    $issues.Add("Possible hard-coded credential: $path ($name)")
                }
            }
        }
    }

    $config = Join-Path $backend 'src\main\resources\application-deploy.properties'
    Write-Host '========== DEPLOYMENT CONFIG ==========' -ForegroundColor Cyan
    $deployText = [IO.File]::ReadAllText($config)
    $mapping = [regex]::Match($deployText,'(?m)^([\w.\-]+)=\$\{APP_ENCRYPTION_KEY\}\s*$')
    if ($mapping.Success) {
        Write-Host "Encryption property mapped: $($mapping.Groups[1].Value) -> APP_ENCRYPTION_KEY"
    } else {
        $issues.Add('Encryption property not mapped; inspect the key property before deployment.')
    }
    $encSource = Join-Path $backend 'src\main\java\com\dellivery\ndrrescue\safety\EncryptionService.java'
    if (Test-Path $encSource) {
        $enc = [IO.File]::ReadAllText($encSource)
        if ($enc -match 'Base64\.getDecoder\(') { Write-Host 'Encryption implementation uses Base64 decoding (verify the expected input length).' }
        if ($enc -match 'AES') { Write-Host 'Encryption implementation references AES.' }
        if ($enc -match 'SHA-256') { Write-Host 'Encryption implementation references SHA-256.' }
        $refs = [regex]::Matches($enc,'\$\{([A-Za-z0-9_.-]+)(?::[^}]*)?\}') |
            ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique
        foreach ($name in $refs) { Write-Host "Encryption configuration property: $name" }
    }
    Write-Host 'Public repository check: tracked and non-ignored filenames, config values, historical private filenames.'
    Write-Host "Tracked paths: $($tracked.Count); candidate paths: $($candidates.Count)"
    Write-Host 'No credentials or customer data printed.'
    if ($issues.Count -gt 0) {
        Write-Host 'AUDIT NEEDS ATTENTION. Do not publish yet.' -ForegroundColor Yellow
        $issues | Sort-Object -Unique | ForEach-Object { Write-Host "  $_" -ForegroundColor Yellow }
    } else {
        Write-Host 'BASIC AUDIT PASSED. Review staged filenames again before committing.' -ForegroundColor Green
    }
    Write-Host 'This is a basic preflight, not proof that all possible secrets or PII are absent.'
} finally { Pop-Location }