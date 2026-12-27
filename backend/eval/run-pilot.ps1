param([string]$PilotZip = "", [string]$Backend = (Get-Location).Path)
$ErrorActionPreference = 'Stop'
$Backend = [IO.Path]::GetFullPath($Backend)
if (-not (Test-Path (Join-Path $Backend 'pom.xml'))) { throw 'Run from the backend directory.' }

if ([string]::IsNullOrWhiteSpace($PilotZip)) {
    $downloads = Join-Path $env:USERPROFILE 'Downloads'
    $exact = Join-Path $downloads '1797841775583-dellivery_pack_v1.1.zip'
    if (Test-Path -LiteralPath $exact) {
        $PilotZip = $exact
    } else {
        $matches = @(Get-ChildItem -LiteralPath $downloads -File -Filter '*dellivery*pack*.zip')
        if ($matches.Count -ne 1) {
            throw 'Specify the path to your original pilot ZIP using -PilotZip "C:\path\to\dellivery_pack_v1.1.zip".'
        }
        $PilotZip = $matches[0].FullName
    }
}
if (-not (Test-Path -LiteralPath $PilotZip -PathType Leaf)) { throw 'Pilot ZIP path not found.' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$privateDir = Join-Path $env:TEMP ("ndr-pilot-" + [Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $privateDir | Out-Null
$fixture = Join-Path $privateDir 'pilot-fixtures.tsv'
$utf8 = New-Object System.Text.UTF8Encoding($false)
try {
    $archive = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $PilotZip).Path)
    try {
        $entries = @($archive.Entries | Where-Object { $_.Name -eq 'sample_conversations.jsonl' })
        if ($entries.Count -ne 1) { throw 'Expected exactly one sample_conversations.jsonl inside the pilot ZIP.' }
        if ($entries[0].Length -gt 10485760) { throw 'Conversation file is unexpectedly large.' }
        $reader = [IO.StreamReader]::new($entries[0].Open(), [Text.Encoding]::UTF8)
        $encoded = New-Object 'System.Collections.Generic.List[string]'
        $ids = New-Object 'System.Collections.Generic.HashSet[string]'
        try {
            while (-not $reader.EndOfStream) {
                $line = $reader.ReadLine()
                if ([string]::IsNullOrWhiteSpace($line)) { continue }
                $row = $line | ConvertFrom-Json
                if ($row.conversation_id -notmatch '^CONV[0-9]+$') { throw 'Invalid case identifier.' }
                if (-not $ids.Add([string]$row.conversation_id)) { throw 'Duplicate fixture ID.' }
                $turns = @($row.customer_turns | Where-Object { $null -ne $_ })
                $g = $row.gold
                $values = @(
                    $row.conversation_id, $row.reason_code, $row.language, $row.city,
                    $row.brand, $g.action, $g.day_offset, $g.slot, $g.line1,
                    $g.landmark, $g.pincode, $g.must_reject_pincode, $turns.Count
                ) + $turns
                $b64 = foreach ($value in $values) {
                    [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes([string]$value))
                }
                $encoded.Add(($b64 -join "`t"))
            }
        } finally { $reader.Dispose() }
    } finally { $archive.Dispose() }
    if ($encoded.Count -ne 300) { throw "Expected 300 conversations; received $($encoded.Count)." }
    [IO.File]::WriteAllLines($fixture,$encoded.ToArray(),$utf8)
    Write-Host 'Loaded 300 private fixtures. Running offline replay (no live TMS or customer messages).' -ForegroundColor Green
    Push-Location $Backend
    try {
        Remove-Item -LiteralPath (Join-Path $Backend 'target\pilot-eval-summary.txt'), (Join-Path $Backend 'target\pilot-eval-results.csv') -ErrorAction SilentlyContinue
        & mvn '-Dtest=PilotConversationReplayTest' "-Dpilot.fixture=$fixture" test
        $code = $LASTEXITCODE
        $summary = Join-Path $Backend 'target\pilot-eval-summary.txt'
        $csv = Join-Path $Backend 'target\pilot-eval-results.csv'
        if ((Test-Path $summary) -and (Test-Path $csv)) {
            $output = Join-Path $Backend 'eval\results'
            New-Item -ItemType Directory -Path $output -Force | Out-Null
            Copy-Item -LiteralPath $summary -Destination (Join-Path $output 'pilot-eval-summary.txt') -Force
            Copy-Item -LiteralPath $csv -Destination (Join-Path $output 'pilot-eval-results.csv') -Force
            Write-Host "PII-free report saved in $output" -ForegroundColor Green
        }
        if ($code -ne 0) { throw "Maven replay returned exit code $code. Review the report if generated." }
    } finally { Pop-Location }
} finally {
    Remove-Item -LiteralPath $privateDir -Recurse -Force -ErrorAction SilentlyContinue
}