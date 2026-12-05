<#
.SYNOPSIS
Runs local DexSQL checks and compares their hit counts against an optional baseline.
.DESCRIPTION
-MatrixFile takes a UTF-8 CSV: version,version_code,cache_file,rules_file.
Use a unique version label per cache (include the host for multi-host runs).
Cache and rules paths are relative to the matrix file or absolute.
Each rules file takes one check per line: rule_id|SQL|versions|required_or_optional.
SQL must return one column named hits and exactly one row with a nonnegative count.
Versions defaults to * and accepts codes, comma-separated codes and inclusive ranges.
Priority defaults to required. Lines starting with # are ignored.
-ReplayReport takes a previously generated CSV (also accepts historical fixture CSVs)
without invoking DexSQL. -Baseline accepts the same format. Hits 0 and >1 distinguish
missing and ambiguous checks; an absent count is an error. Checks expect one hit.
Exit 1 for failing required checks or removal of a required baseline check; optional
failures and other baseline changes are reported without independently failing the run.
.EXAMPLE
.\tools\dexsql-query.ps1 -MatrixFile .\build\anchor-inputs.csv -Report .\build\anchor-report.csv
.EXAMPLE
.\tools\dexsql-query.ps1 -ReplayReport .\tools\fixtures\anchor-report-e2e.csv -Baseline .\tools\fixtures\anchor-report-green.csv
#>
[CmdletBinding(DefaultParameterSetName = 'Query')]
param(
    [Parameter(Mandatory = $true, ParameterSetName = 'Query')][string]$SqlFile,
    [Parameter(ParameterSetName = 'Query')][int]$Limit = 200,
    [Parameter(ParameterSetName = 'Query')][string]$CacheFile = 'tmp-dexsql-cache\cache.dxc2',
    [Parameter(Mandatory = $true, ParameterSetName = 'Matrix')][string]$MatrixFile,
    [Parameter(Mandatory = $true, ParameterSetName = 'Replay')][string]$ReplayReport,
    [Parameter(ParameterSetName = 'Matrix')]
    [Parameter(ParameterSetName = 'Replay')][string]$Baseline,
    [Parameter(ParameterSetName = 'Matrix')]
    [Parameter(ParameterSetName = 'Replay')][string]$Report,
    [Parameter(ParameterSetName = 'Query')]
    [Parameter(ParameterSetName = 'Matrix')][string]$DexSql = 'c:\Develop\Github\Tools\dexsql-windows-amd64.exe'
)

$ErrorActionPreference = 'Stop'

function Get-InputFile([string]$Path, [string]$Base = (Get-Location).Path) {
    if ([string]::IsNullOrWhiteSpace($Path)) { throw 'An input path is empty.' }
    if (-not [IO.Path]::IsPathRooted($Path)) { $Path = Join-Path $Base $Path }
    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) { throw "File not found: $Path" }
    (Resolve-Path -LiteralPath $Path).Path
}

function Invoke-DexSql([string]$Cache, [string]$Sql, [int]$RowLimit) {
    $ErrorActionPreference = 'Continue'
    $PSNativeCommandUseErrorActionPreference = $false
    if (Get-Variable PSNativeCommandArgumentPassing -ErrorAction SilentlyContinue) {
        $PSNativeCommandArgumentPassing = 'Standard'
    } else {
        # Escape quoted SQL for Windows PowerShell's legacy native argument passing.
        $Sql = $Sql -replace '(\\*)"', '$1$1\"'
    }
    $lines = @(& $script:exe query-cache --cache-file $Cache --sql $Sql --limit $RowLimit 2>&1)
    [pscustomobject]@{ Code = $LASTEXITCODE; Lines = $lines }
}

function Convert-Count([string]$Value) {
    $count = 0L
    if ($Value -notmatch '^\d+$' -or -not [long]::TryParse($Value, [ref]$count)) {
        throw "Invalid hit count: '$Value'"
    }
    $count
}

function New-Result([string]$Version, [string]$Id, $Hits, [string]$Priority) {
    $status = if ($null -eq $Hits) { 'error' }
        elseif ($Hits -eq 0) { 'missing' }
        elseif ($Hits -eq 1) { 'pass' }
        else { 'ambiguous' }
    [pscustomobject][ordered]@{ version = $Version; rule_id = $Id; hits = $Hits; status = $status; priority = $Priority }
}

function Get-Priority([string]$Value) {
    if ($Value -eq '') { return 'required' }
    if ($Value -in @('required', 'optional')) { return $Value.ToLowerInvariant() }
    throw "Invalid check priority: '$Value'"
}

function Test-CheckVersion([string]$Filter, [long]$VersionCode) {
    if ($Filter -in @('', '*')) { return $true }
    $applies = $false
    foreach ($item in ($Filter -split ',')) {
        if ($item.Trim() -notmatch '^(\d+)(?:-(\d+))?$') { throw "Invalid version filter: '$Filter'" }
        $min = Convert-Count $Matches[1]
        $max = if ($Matches[2]) { Convert-Count $Matches[2] } else { $min }
        if ($min -eq 0 -or $max -lt $min) { throw "Invalid version filter: '$Filter'" }
        if ($VersionCode -ge $min -and $VersionCode -le $max) { $applies = $true }
    }
    $applies
}

function Read-Report([string]$File) {
    $rows = @(Import-Csv -LiteralPath $File -Encoding UTF8)
    if (!$rows.Count) { throw "Empty report: $File" }
    foreach ($row in $rows) {
        if ([string]::IsNullOrWhiteSpace($row.version) -or [string]::IsNullOrWhiteSpace($row.rule_id) -or
            $null -eq $row.hits -or $row.status -notin @('pass', 'redlight', 'missing', 'ambiguous', 'error')) {
            throw "Invalid report row in $File"
        }
        $hits = if ($row.hits -ne '') { Convert-Count $row.hits } else { $null }
        $result = New-Result $row.version $row.rule_id $hits (Get-Priority $row.priority)
        if ($result.status -ne $row.status -and !($row.status -eq 'redlight' -and $result.status -in @('missing', 'ambiguous'))) {
            throw "Inconsistent report status in ${File}: $($row.version)/$($row.rule_id)"
        }
        $result
    }
}

function Index-Results($Results) {
    $index = @{}
    foreach ($result in $Results) {
        $key = '{0}:{1}/{2}' -f $result.version.Length, $result.version, $result.rule_id
        if ($index.ContainsKey($key)) { throw "Duplicate check: $($result.version)/$($result.rule_id)" }
        $index[$key] = $result
    }
    ,$index
}

function Get-MatrixPlan([string]$File) {
    $base = Split-Path -Parent $File
    $seen = @{}
    foreach ($inputRow in (Import-Csv -LiteralPath $File -Encoding UTF8)) {
        $version = ([string]$inputRow.version).Trim()
        if ($version -eq '' -or $seen.ContainsKey($version)) { throw "Missing or duplicate version label: '$version'" }
        $seen[$version] = $true
        $code = Convert-Count $inputRow.version_code
        if ($code -eq 0) { throw "version_code must be positive for $version" }
        $cache = Get-InputFile $inputRow.cache_file $base
        $rules = Get-InputFile $inputRow.rules_file $base
        $ids = @{}
        foreach ($line in (Get-Content -LiteralPath $rules -Encoding UTF8)) {
            if ($line -match '^\s*(?:#|$)') { continue }
            $fields = $line -split '\|'
            if ($fields.Count -notin 2, 3, 4 -or $fields[0] -notmatch '^[A-Za-z0-9_.-]+$' -or
                $fields[1] -notmatch '^\s*SELECT\s') { throw "Invalid check in ${rules}: $line" }
            $priority = Get-Priority ([string]$fields[3]).Trim()
            if (-not (Test-CheckVersion ([string]$fields[2]).Trim() $code)) { continue }
            $id = $fields[0]
            if ($ids.ContainsKey($id)) { throw "Multiple applicable checks: $version/$id" }
            $ids[$id] = $true
            [pscustomobject]@{ Version = $version; Id = $id; Cache = $cache; Sql = $fields[1]; Priority = $priority }
        }
        if (!$ids.Count) { throw "No applicable checks for $version" }
    }
}

try {
    if ($PSCmdlet.ParameterSetName -ne 'Replay') { $exe = Get-InputFile $DexSql }
    if ($PSCmdlet.ParameterSetName -eq 'Query') {
        $sql = Get-Content -Raw -LiteralPath (Get-InputFile $SqlFile) -Encoding UTF8
        $query = Invoke-DexSql (Get-InputFile $CacheFile) $sql $Limit
        foreach ($line in $query.Lines) {
            if ($line -is [System.Management.Automation.ErrorRecord]) { [Console]::Error.WriteLine($line.ToString()) }
            else { Write-Output $line }
        }
        exit $query.Code
    }

    $baselineIndex = if ($Baseline) { Index-Results (Read-Report (Get-InputFile $Baseline)) } else { @{} }
    $results = if ($PSCmdlet.ParameterSetName -eq 'Replay') {
        Read-Report (Get-InputFile $ReplayReport)
    } else {
        $plan = @(Get-MatrixPlan (Get-InputFile $MatrixFile))
        if (!$plan.Count) { throw 'Matrix has no checks.' }
        foreach ($check in $plan) {
            $query = Invoke-DexSql $check.Cache $check.Sql 2
            $hits = $null
            try {
                if ($query.Code -ne 0) { throw (($query.Lines | ForEach-Object { $_.ToString() }) -join ' ') }
                $cells = @($query.Lines | Where-Object { $_ -is [string] -and $_ -match '^\s*\|' })
                if ($cells.Count -ne 2 -or $cells[0] -notmatch '^\s*\|\s*hits\s*\|\s*$' -or
                    $cells[1] -notmatch '^\s*\|\s*(\d+)\s*\|\s*$') { throw 'Expected one row in a single hits column.' }
                $hits = Convert-Count $Matches[1]
            } catch {
                Write-Warning "$($check.Version)/$($check.Id): $_"
            }
            New-Result $check.Version $check.Id $hits $check.Priority
        }
    }
    $results = @($results | Sort-Object version, rule_id)
    $currentIndex = Index-Results $results
    if ($Report) { $results | Export-Csv -LiteralPath $Report -NoTypeInformation -Encoding UTF8 }
    $results | Format-Table -AutoSize | Out-Host

    $failed = @($results | Where-Object { $_.priority -eq 'required' -and $_.status -ne 'pass' }).Count
    if ($Baseline) {
        $changes = 0
        foreach ($key in ($currentIndex.Keys | Sort-Object)) {
            $row = $currentIndex[$key]
            $old = $baselineIndex[$key]
            if (!$old) {
                Write-Host "Added $($row.version)/$($row.rule_id): $($row.status) ($($row.priority), hits=$($row.hits))"
                $changes++
            } elseif ($row.hits -ne $old.hits -or $row.status -ne $old.status -or $row.priority -ne $old.priority) {
                Write-Host "Changed $($row.version)/$($row.rule_id): $($old.status) ($($old.priority), hits=$($old.hits)) -> $($row.status) ($($row.priority), hits=$($row.hits))"
                $changes++
            }
        }
        foreach ($key in ($baselineIndex.Keys | Sort-Object)) {
            if ($currentIndex.ContainsKey($key)) { continue }
            $old = $baselineIndex[$key]
            Write-Host "Removed $($old.version)/$($old.rule_id): $($old.status) ($($old.priority), hits=$($old.hits))"
            $changes++
            if ($old.priority -eq 'required') { $failed++ }
        }
        Write-Host "Baseline changes: $changes"
    }
    Write-Host "Checks: $($results.Count); required failures: $failed"
    if ($failed) { exit 1 }
    exit 0
} catch {
    [Console]::Error.WriteLine($_.ToString())
    exit 1
}
