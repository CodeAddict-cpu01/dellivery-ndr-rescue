param(
    [string]$BackendUrl = 'http://localhost:8000',
    [string]$TmsUrl = 'https://d2fx6o52qv8n2b.cloudfront.net'
)
$ErrorActionPreference = 'Stop'
$BackendUrl = $BackendUrl.TrimEnd('/')
$TmsUrl = $TmsUrl.TrimEnd('/')

# Creates new sandbox-only tenants and NDRs. Never uses or prints the pilot API key.
function Status-Code($err) {
    try { return [int]$err.Exception.Response.StatusCode }
    catch { return 0 }
}
function Sandbox-Request {
    param([string]$Method, [string]$Path, [string]$Key = '', $Payload = $null)
    $params = @{
        Uri = "$TmsUrl$Path"; Method = $Method; TimeoutSec = 45
        ErrorAction = 'Stop'
    }
    if ($Key) { $params.Headers = @{ Authorization = "Bearer $Key" } }
    if ($null -ne $Payload) {
        $params.ContentType = 'application/json; charset=utf-8'
        $params.Body = ConvertTo-Json $Payload -Depth 10 -Compress
    }
    for ($attempt = 0; $attempt -lt 5; $attempt++) {
        try { return Invoke-RestMethod @params }
        catch {
            $status = Status-Code $_
            if ($attempt -eq 4 -or ($status -ne 0 -and $status -ne 429 -and $status -lt 500)) {
                throw "Sandbox request failed (HTTP $status)."
            }
            $delay = [int][Math]::Min(16, [Math]::Pow(2, $attempt))
            if ($status -eq 429) {
                $delay = 60
                try {
                    $ra = $_.Exception.Response.Headers['Retry-After']
                    $seconds = 0
                    if ([int]::TryParse([string]$ra, [ref]$seconds)) {
                        $delay = [Math]::Max(1, $seconds)
                    }
                } catch {}
                Write-Host "Sandbox rate limit; waiting $delay seconds." -ForegroundColor Yellow
            }
            Start-Sleep -Seconds $delay
        }
    }
}
function Eval-Post {
    param([string]$Path, $Payload)
    $params = @{
        Method='Post'; Uri="$BackendUrl$Path"; ContentType='application/json; charset=utf-8'
        Body=(ConvertTo-Json $Payload -Depth 10 -Compress); TimeoutSec=240; ErrorAction='Stop'
    }
    try { return Invoke-RestMethod @params }
    catch {
        $status = Status-Code $_
        # Never blindly repeat customer messages if the HTTP response is lost.
        throw "Evaluation request failed (HTTP $status). Check backend terminal."
    }
}
function New-TestKey {
    param([string]$Group)
    $tenant = Sandbox-Request -Method Post -Path '/v1/sandbox/tenants' -Payload @{
        name = "NDR Rescue live smoke $Group $([Guid]::NewGuid().ToString('N').Substring(0,8))"
    }
    if (-not $tenant.api_key) { throw 'Sandbox did not return a key.' }
    return [string]$tenant.api_key
}
function Assert-Result {
    param([bool]$Condition, [string]$Failure)
    if (-not $Condition) { throw "ASSERT: $Failure" }
}
function Print-Replies {
    param($Response)
    foreach ($msg in @($Response.messages | Where-Object { $_ -ne $null })) {
        $safe = [regex]::Replace([string]$msg.text, 'https?://\S+', '[SECURE LINK REDACTED]')
        Write-Host "  AGENT: $safe"
    }
}
function Send-Customer {
    param([string]$Session, [string]$Text)
    Write-Host "  CUSTOMER: $Text"
    $reply = Eval-Post -Path "/api/eval/conversations/$Session/messages" -Payload @{text=$Text}
    Print-Replies $reply
    return $reply
}
function Read-Shipment {
    param([string]$Key, [string]$Awb)
    return Sandbox-Request -Method Get -Path "/v1/shipments/$Awb" -Key $Key
}
function Count-Event {
    param($Shipment, [string]$EventName)
    return @($Shipment.timeline | Where-Object { $_.event -eq $EventName }).Count
}

$health = Invoke-RestMethod -Uri "$BackendUrl/actuator/health" -TimeoutSec 10
Assert-Result ($health.status -eq 'UP') 'Backend is not healthy.'
Write-Host 'Backend health: UP' -ForegroundColor Green
$today = [TimeZoneInfo]::ConvertTimeFromUtc(
    [DateTime]::UtcNow, [TimeZoneInfo]::FindSystemTimeZoneById('India Standard Time')).Date
$delivery = $today.AddDays(1)
if ($delivery.DayOfWeek -eq [DayOfWeek]::Sunday) { $delivery = $delivery.AddDays(1) }
$date = $delivery.ToString('yyyy-MM-dd')
$names = @(
    @{action='REATTEMPT'; reason='CUSTOMER_NOT_REACHABLE'; group=1},
    @{action='STOP'; reason='CUSTOMER_NOT_REACHABLE'; group=1},
    @{action='ADDRESS_UPDATE'; reason='ADDRESS_ISSUE'; group=2},
    @{action='PREPAID'; reason='COD_NOT_READY'; group=2},
    @{action='RTO'; reason='CUSTOMER_REFUSED'; group=2}
)
$keys = @{}
$results = New-Object 'System.Collections.Generic.List[object]'
foreach ($case in $names) {
    $action = $case.action
    Write-Host ''
    Write-Host "========== $action ==========" -ForegroundColor Cyan
    try {
        $group = [int]$case.group
        if (-not $keys.ContainsKey($group)) {
            $keys[$group] = New-TestKey -Group ([string]$group)
            Write-Host 'Created isolated sandbox test tenant (key hidden).'
        }
        $key = [string]$keys[$group]
        $event = Sandbox-Request -Method Post -Path '/v1/sandbox/ndr' -Key $key -Payload @{
            reason_code=$case.reason; language='en'; customer_name='Synthetic Test Customer'
        }
        Assert-Result (-not [string]::IsNullOrWhiteSpace([string]$event.awb)) 'No fresh AWB returned.'
        $awb = [string]$event.awb
        $start = Eval-Post -Path '/api/eval/conversations' -Payload @{
            awb=$awb; tms_api_key=$key
        }
        Assert-Result (-not [string]::IsNullOrWhiteSpace([string]$start.conversation_id)) 'Missing conversation_id.'
        Assert-Result (@($start.messages | Where-Object { $_.text }).Count -ge 1) 'No opening agent message.'
        $session = [string]$start.conversation_id
        Print-Replies $start

        switch ($action) {
            'REATTEMPT' {
                $null = Send-Customer $session 'Please deliver again'
                $null = Send-Customer $session "$date morning"
                $reply = Send-Customer $session 'Yes'
                $verified = Read-Shipment $key $awb
                Assert-Result ([string]$verified.next_attempt.date -eq $date) 'Wrong or missing reattempt date.'
                Assert-Result ([string]$verified.next_attempt.slot -eq 'morning') 'Wrong or missing slot.'
                $null = Send-Customer $session 'Yes'
                $verified = Read-Shipment $key $awb
                Assert-Result ((Count-Event $verified 'REATTEMPT_SCHEDULED') -eq 1) 'Duplicate or absent reschedule timeline event.'
            }
            'STOP' {
                $reply = Send-Customer $session 'STOP'
                $verified = Read-Shipment $key $awb
                Assert-Result ($verified.opted_out -eq $true) 'TMS opt-out flag not set.'
                $after = Send-Customer $session 'Please deliver again'
                Assert-Result (@($after.messages | Where-Object { $_ -ne $null }).Count -eq 0) 'Agent sent another message after STOP.'
                Assert-Result ((Count-Event $verified 'CUSTOMER_OPTED_OUT') -eq 1) 'Duplicate or absent opt-out timeline event.'
            }
            'ADDRESS_UPDATE' {
                $line = 'Flat 302, Shanti Apartments, Sector 21'
                $landmark = 'SBI ATM'
                $null = Send-Customer $session "The address is wrong. It is $line, near $landmark, city: Delhi, pincode 11001"
                $before = Read-Shipment $key $awb
                Assert-Result ((Count-Event $before 'ADDRESS_UPDATED') -eq 0) 'Invalid pincode was written.'
                $null = Send-Customer $session 'Correct pincode is 110016'
                $reply = Send-Customer $session 'Yes'
                $verified = Read-Shipment $key $awb
                Assert-Result ([string]$verified.address.line1 -eq $line) 'Corrected address did not match.'
                Assert-Result ([string]$verified.address.landmark -eq $landmark) 'Landmark did not match.'
                Assert-Result ([string]$verified.address.city -eq 'Delhi') 'City did not match.'
                Assert-Result ([string]$verified.address.pincode -eq '110016') 'Corrected pincode did not match.'
                Assert-Result ((Count-Event $verified 'ADDRESS_UPDATED') -eq 1) 'Duplicate or absent address timeline event.'
            }
            'PREPAID' {
                $null = Send-Customer $session 'I did not have cash. Can I pay online instead?'
                $reply = Send-Customer $session 'Yes'
                $verified = Read-Shipment $key $awb
                Assert-Result ([string]$verified.payment_mode -eq 'PREPAID_PENDING') 'TMS payment mode not prepaid pending.'
                Assert-Result (-not [string]::IsNullOrWhiteSpace([string]$verified.payment_link)) 'TMS did not return a payment link.'
                $customerText = @($reply.messages | ForEach-Object { [string]$_.text }) -join [Environment]::NewLine
                Assert-Result ($customerText.Contains([string]$verified.payment_link)) 'Verified payment link not present in customer-facing response.'
                Assert-Result ((Count-Event $verified 'PAYMENT_LINK_SENT') -eq 1) 'Duplicate or absent payment timeline event.'
            }
            'RTO' {
                $null = Send-Customer $session 'I never ordered this. Cancel it.'
                $reply = Send-Customer $session 'Yes'
                $verified = Read-Shipment $key $awb
                Assert-Result ([string]$verified.status -eq 'RTO_CONFIRMED') 'TMS RTO was not confirmed.'
                Assert-Result ((Count-Event $verified 'RTO_CONFIRMED') -eq 1) 'Duplicate or absent RTO timeline event.'
            }
        }
        Write-Host "$action : PASSED (verified against TMS)" -ForegroundColor Green
        $results.Add([pscustomobject]@{Action=$action; Result='PASS'; Detail='Verified TMS state'})
    } catch {
        $detail = [string]$_.Exception.Message
        if ($detail -notmatch '^(ASSERT:|Sandbox request failed|Sandbox did not return|Evaluation request failed)') {
            $detail = 'Unexpected local or sandbox error; check backend terminal.'
        }
        Write-Host "$action : FAILED - $detail" -ForegroundColor Red
        $results.Add([pscustomobject]@{Action=$action; Result='FAIL'; Detail=$detail})
    }
}
Write-Host ''
Write-Host '========== LIVE SMOKE SUMMARY ==========' -ForegroundColor Cyan
$results | Format-Table -AutoSize -Wrap
$passed = @($results | Where-Object { $_.Result -eq 'PASS' }).Count
Write-Host "$passed / $($names.Count) live scenarios passed."
if ($passed -ne $names.Count) { exit 1 }
