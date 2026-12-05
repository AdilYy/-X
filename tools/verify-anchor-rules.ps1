<#
.SYNOPSIS
Checks the current JSON anchors on one host/version using an existing official DexSQL cache.
.DESCRIPTION
Selects the narrowest matching rule per id, rejects equal-priority conflicts, checks unique
class/method results, and allows multiple results only for all=true. Shape-only rules are listed
as unanchored. The result checks DEX candidates; runtime reflection and feature behavior still
require device verification.
#>
[CmdletBinding(DefaultParameterSetName = 'Verify')]
param(
    [Parameter(Mandatory = $true, ParameterSetName = 'Verify')][ValidateSet('wechat', 'qq')][string]$HostId,
    [Parameter(Mandatory = $true, ParameterSetName = 'Verify')][long]$VersionCode,
    [Parameter(Mandatory = $true, ParameterSetName = 'Verify')][string]$CacheFile,
    [Parameter(Mandatory = $true, ParameterSetName = 'SelfTest')][switch]$SelfTest,
    [string]$RulesFile,
    [string]$Report,
    [string]$DexSql = 'C:\Develop\Github\Tools\dexsql-windows-amd64.exe'
)

$ErrorActionPreference = 'Stop'

function Quote-Sql([string]$Value) { "'" + $Value.Replace("'", "''") + "'" }
function Contains-Sql([string]$Column, [string]$Value) {
    if ($Value -notmatch '[\\%_]') { return "$Column LIKE $(Quote-Sql ('%' + $Value + '%'))" }
    $escaped = $Value.Replace('\', '\\').Replace('%', '\%').Replace('_', '\_')
    "$Column LIKE $(Quote-Sql ('%' + $escaped + '%')) ESCAPE '\'"
}
function Prefix-Sql([string]$Column, [string]$Value) {
    if ($Value -notmatch '[\\%_]') { return "$Column LIKE $(Quote-Sql ($Value + '%'))" }
    $escaped = $Value.Replace('\', '\\').Replace('%', '\%').Replace('_', '\_')
    "$Column LIKE $(Quote-Sql ($escaped + '%')) ESCAPE '\'"
}
function Type-Descriptor([string]$Type) {
    if ($Type -match '^(\[+|L.+;$|[VZBCSIJFD]$)') { return $Type }
    if ($Type.EndsWith('[]')) { return '[' + (Type-Descriptor $Type.Substring(0, $Type.Length - 2)) }
    $primitives = @{ void='V'; boolean='Z'; byte='B'; char='C'; short='S'; int='I'; long='J'; float='F'; double='D' }
    if ($primitives.ContainsKey($Type)) { return $primitives[$Type] }
    return 'L' + $Type.Replace('.', '/') + ';'
}
function Has-Anchor($rule) {
    return [bool]($rule.strings -or $rule.classStrings -or $rule.invokes -or $rule.methodName -or
            $rule.usingFields -or $rule.anyOf -or $rule.methodShape -or $rule.classShape -or $rule.descriptor)
}
function Check-Keys($value, [string[]]$keys) {
    if ($null -eq $value) { return }
    foreach ($property in $value.PSObject.Properties) {
        if ($property.Name -notin $keys) { throw "Unsupported condition: $($property.Name)" }
    }
}
function Pattern-Value($pattern, [string]$defaultMode = 'equals') {
    if ($pattern -is [string]) { return $pattern }
    Check-Keys $pattern @('value', 'match', 'ignoreCase')
    if ($null -eq $pattern.value -or $pattern.ignoreCase -or
            ($pattern.match -and $pattern.match -notin @('equals', $defaultMode))) { throw 'Unsupported string pattern.' }
    return [string]$pattern.value
}
function String-Predicate($pattern) {
    $value = Pattern-Value $pattern 'contains'
    if ($pattern -isnot [string] -and $pattern.match -eq 'equals') { return 'value = ' + (Quote-Sql $value) }
    return Contains-Sql 'value' $value
}
function Class-Predicate($shape, [string]$column) {
    Check-Keys $shape @('usingStrings', 'descriptor', 'name', 'methods')
    $parts = @()
    if ($shape.descriptor) { $parts += "$column = $(Quote-Sql $shape.descriptor)" }
    if ($shape.name) { $parts += "$column = $(Quote-Sql (Type-Descriptor (Pattern-Value $shape.name)))" }
    foreach ($pattern in $shape.usingStrings) {
        $test = String-Predicate $pattern
        $parts += "$column IN (SELECT method_class FROM method_strings WHERE $test)"
    }
    foreach ($method in @($shape.methods | Where-Object { $null -ne $_ })) {
        $methodAlias = ($column -replace '[^A-Za-z0-9]', '') + 'cm'
        $condition = (Method-Predicate $method $methodAlias) -join ' AND '
        if (!$condition) { throw 'Unsupported empty class method shape.' }
        $parts += "$column IN (SELECT $methodAlias.class_descriptor FROM methods $methodAlias WHERE $condition)"
    }
    if (!$parts.Count) { throw 'Unsupported empty class shape.' }
    return $parts
}
function Method-Predicate($shape, [string]$alias = 'm') {
    Check-Keys $shape @('descriptor', 'paramCount', 'returnType', 'declaredClass', 'declaredClassShape',
            'params', 'invokes', 'name', 'usingStrings')
    $parts = @()
    if ($shape.descriptor) { $parts += "$alias.descriptor = $(Quote-Sql $shape.descriptor)" }
    if ($null -ne $shape.paramCount) { $parts += "$alias.param_count = $($shape.paramCount)" }
    if ($shape.name) { $parts += "$alias.name = $(Quote-Sql (Pattern-Value $shape.name))" }
    if ($shape.returnType) {
        $parts += "$alias.return_descriptor = $(Quote-Sql (Type-Descriptor (Pattern-Value $shape.returnType)))"
    }
    if ($shape.declaredClass) {
        $parts += "$alias.class_descriptor = $(Quote-Sql (Type-Descriptor (Pattern-Value $shape.declaredClass)))"
    }
    if ($shape.declaredClassShape) { $parts += Class-Predicate $shape.declaredClassShape "$alias.class_descriptor" }
    foreach ($text in $shape.usingStrings) {
        $parts += "$alias.descriptor IN (SELECT method FROM method_strings WHERE $(String-Predicate $text))"
    }
    if ($shape.params) {
        Check-Keys $shape.params @('count', 'positional')
        if ($null -ne $shape.params.count) {
            $range = @($shape.params.count)
            if ($range.Count -notin @(1, 2) -or @($range | Where-Object {
                    $_ -isnot [int] -and $_ -isnot [long] -or $_ -lt 0 -or $_ -gt [int]::MaxValue
                }).Count -or $range[0] -gt $range[-1]) { throw 'Unsupported parameter count range.' }
            $parts += "$alias.param_count >= $($range[0])"
            $parts += "$alias.param_count <= $($range[-1])"
        }
        $positional = @($shape.params.positional | Where-Object { $null -ne $_ })
        if (!$positional.Count -and $null -eq $shape.params.count) { throw 'Unsupported empty parameter shape.' }
        if ($positional.Count) { $parts += "$alias.param_count = $($positional.Count)" }
        for ($index = 0; $index -lt $positional.Count; $index++) {
            $param = $positional[$index]
            Check-Keys $param @('type', 'typeShape')
            $parameterAlias = $alias + 'p' + $index
            $methodAlias = $alias + 'pm' + $index
            $conditions = @("$parameterAlias.ordinal = $index")
            if ($param.type) {
                $conditions += "$parameterAlias.descriptor = $(Quote-Sql (Type-Descriptor (Pattern-Value $param.type)))"
            }
            if ($param.typeShape) { $conditions += Class-Predicate $param.typeShape "$parameterAlias.descriptor" }
            $parts += "$alias.descriptor IN (SELECT $methodAlias.descriptor FROM methods $methodAlias " +
                    "JOIN proto_params $parameterAlias ON $methodAlias.file_id = $parameterAlias.file_id " +
                    "AND $methodAlias.proto_idx = $parameterAlias.proto_idx WHERE $($conditions -join ' AND '))"
        }
    }
    foreach ($callee in $shape.invokes) {
        # Nested method scopes use different aliases.
        $next = $alias + 'c'
        $inner = (Method-Predicate $callee $next) -join ' AND '
        if (!$inner) { throw 'Unsupported empty invoke shape.' }
        $parts += "$alias.descriptor IN (SELECT method FROM method_calls WHERE callee IN (SELECT $next.descriptor FROM methods $next WHERE $inner))"
    }
    return $parts
}
function Rule-Predicate($rule) {
    Check-Keys $rule @('id', 'name', 'strings', 'exactStrings', 'classStrings', 'invokes', 'usingFields',
            'methodName', 'paramCount', 'paramTypes', 'returnType', 'packagePrefix', 'anyOf', 'noneOf',
            'kind', 'all', 'minVersionCode', 'maxVersionCode', 'methodShape', 'classShape', 'derive', 'descriptor')
    if ($rule.kind -and $rule.kind -notin @('method', 'class')) { throw "Unsupported target kind: $($rule.kind)" }
    if ($rule.derive) { $null = Derived-Predicate $rule @{ Predicate = '1 = 0' } }
    $where = @()
    if ($rule.kind -ne 'class') {
        $where += "m.name <> '<clinit>'"
        $where += '(m.access_flags & 4160) = 0'
    }
    foreach ($text in $rule.strings) {
        $match = if ($rule.exactStrings) { 'value = ' + (Quote-Sql $text) } else { Contains-Sql 'value' $text }
        $where += "m.descriptor IN (SELECT method FROM method_strings WHERE $match)"
    }
    foreach ($text in $rule.classStrings) {
        $where += 'm.class_descriptor IN (SELECT method_class FROM method_strings WHERE ' +
                (Contains-Sql 'value' $text) + ')'
    }
    foreach ($callee in $rule.invokes) {
        $where += 'm.descriptor IN (SELECT method FROM method_calls WHERE callee = ' + (Quote-Sql $callee) + ')'
    }
    foreach ($type in $rule.usingFields) {
        $where += 'm.descriptor IN (SELECT method FROM method_field_accesses WHERE field_type = ' +
                (Quote-Sql $type) + ')'
    }
    if ($rule.methodName) { $where += 'm.name = ' + (Quote-Sql $rule.methodName) }
    if ($rule.descriptor) {
        $column = if ($rule.kind -eq 'class') { 'm.class_descriptor' } else { 'm.descriptor' }
        $where += "$column = $(Quote-Sql $rule.descriptor)"
    }
    if ($null -ne $rule.paramCount) { $where += 'm.param_count = ' + $rule.paramCount }
    if ($null -ne $rule.paramTypes) {
        $parameters = @($rule.paramTypes | ForEach-Object { Type-Descriptor $_ }) -join ','
        $where += 'm.param_descriptors = ' + (Quote-Sql $parameters)
    }
    if ($rule.returnType) { $where += 'm.return_descriptor = ' + (Quote-Sql (Type-Descriptor $rule.returnType)) }
    if ($rule.packagePrefix) { $where += Prefix-Sql 'm.class_descriptor' $rule.packagePrefix }
    if ($rule.methodShape) { $where += Method-Predicate $rule.methodShape }
    if ($rule.classShape) { $where += Class-Predicate $rule.classShape 'm.class_descriptor' }
    $groups = @($rule.anyOf | Where-Object { $null -ne $_ })
    if ($groups.Count) {
        $parts = @($groups | ForEach-Object { '(' + ((Rule-Predicate $_) -join ' AND ') + ')' })
        $where += '(' + ($parts -join ' OR ') + ')'
    }
    foreach ($group in @($rule.noneOf)) {
        if ($null -eq $group) { continue }
        $body = (Rule-Predicate $group) -join ' AND '
        if ($body) { $where += "NOT ($body)" }
    }
    return $where
}
function Derived-Predicate($rule, $upstream) {
    $derive = $rule.derive
    Check-Keys $derive @('from', 'use', 'paramCount', 'returnType', 'invokeParamCount', 'invokeReturnType')
    $count = if ($null -ne $derive.paramCount) { $derive.paramCount } else { $rule.paramCount }
    $returns = if ($derive.returnType) { $derive.returnType } else { $rule.returnType }
    $where = @("m.name <> '<clinit>'", '(m.access_flags & 4160) = 0')
    if ($null -ne $count) { $where += "m.param_count = $count" }
    if ($returns) { $where += 'm.return_descriptor = ' + (Quote-Sql (Type-Descriptor $returns)) }
    $source = "FROM methods m WHERE $($upstream.Predicate)"
    switch ($derive.use) {
        'invoke' { $where += "m.descriptor IN (SELECT method FROM method_calls WHERE callee IN (SELECT m.descriptor $source))" }
        'paramReturnType' {
            if ($null -ne $rule.paramCount -and $rule.paramCount -ne 1) { throw 'Unsupported derived parameter count.' }
            $where += 'm.param_count = 1'
            $where += "m.param_descriptors IN (SELECT m.return_descriptor $source)"
        }
        'invokeReturnType' {
            $callee = @("d.class_descriptor IN (SELECT m.return_descriptor $source)")
            if ($null -ne $derive.invokeParamCount) { $callee += "d.param_count = $($derive.invokeParamCount)" }
            if ($derive.invokeReturnType) { $callee += 'd.return_descriptor = ' + (Quote-Sql (Type-Descriptor $derive.invokeReturnType)) }
            $where += "m.descriptor IN (SELECT method FROM method_calls WHERE callee IN (SELECT d.descriptor FROM methods d WHERE $($callee -join ' AND ')))"
        }
        default { throw "Unsupported derivation: $($derive.use)" }
    }
    return $where
}
function Group-CountQueries([string[]]$Queries, [int]$MaxChars = 20000) {
    $batch = [System.Collections.Generic.List[string]]::new()
    $size = 0
    foreach ($sql in $Queries) {
        $cost = 2 * $sql.Length + 10
        if ($cost -gt $MaxChars) { throw 'A single query exceeds the native command argument budget.' }
        if ($batch.Count -gt 0 -and $size + $cost -gt $MaxChars) {
            [pscustomobject]@{ Queries = $batch.ToArray() }
            $batch.Clear()
            $size = 0
        }
        $batch.Add($sql)
        $size += $cost
    }
    if ($batch.Count -gt 0) { [pscustomobject]@{ Queries = $batch.ToArray() } }
}
function Count-Queries([string[]]$Queries) {
    $ErrorActionPreference = 'Continue'
    $PSNativeCommandUseErrorActionPreference = $false
    if (Get-Variable PSNativeCommandArgumentPassing -ErrorAction SilentlyContinue) {
        $PSNativeCommandArgumentPassing = 'Standard'
    }
    foreach ($batch in @(Group-CountQueries $Queries)) {
        $arguments = @('query-cache', '--cache-file', $CacheFile, '--limit', '2')
        foreach ($sql in $batch.Queries) { $arguments += @('--sql', $sql) }
        $lines = @(& $DexSql @arguments 2>&1)
        if ($LASTEXITCODE -ne 0) { throw ($lines -join ' ') }
        $cells = @($lines | Where-Object { $_ -is [string] -and $_ -match '^\s*\|' })
        if ($cells.Count -ne 2 * $batch.Queries.Count) { throw 'Expected a hits count for each query.' }
        for ($i = 0; $i -lt $batch.Queries.Count; $i++) {
            if ($cells[2 * $i] -notmatch '^\s*\|\s*hits\s*\|\s*$' -or
                    $cells[2 * $i + 1] -notmatch '^\s*\|\s*(\d+)\s*\|\s*$') {
                throw 'Invalid hits count.'
            }
            [long]$Matches[1]
        }
    }
}

if ($SelfTest) {
    $batches = @(Group-CountQueries @('a', 'bbbb', 'cc') 35)
    if ($batches.Count -ne 2 -or ($batches.Queries -join '|') -ne 'a|bbbb|cc') { throw 'Query batching changed count/order.' }
    if (@(Group-CountQueries @()).Count -ne 0) { throw 'Empty query list produced a batch.' }
    $oversized = $false
    try { $null = Group-CountQueries @('long') 10 } catch { $oversized = $true }
    if (!$oversized) { throw 'Oversized single query was accepted.' }
    $checked = 0
    foreach ($hostName in @('wechat', 'qq')) {
        $bundled = Get-Content (Join-Path $PSScriptRoot "../app/src/main/assets/anchors/$hostName.json") -Raw -Encoding UTF8 | ConvertFrom-Json
        foreach ($rule in $bundled.rules) {
            $null = Rule-Predicate $rule
            if ($rule.derive) { $null = Derived-Predicate $rule @{ Predicate = 'm.descriptor = ''Lfixture/A;->get()Lfixture/B;''' } }
            $checked++
        }
    }
    $shape = '{"methodShape":{"invokes":[{"declaredClassShape":{"usingStrings":["business"]},"returnType":"boolean","paramCount":0}]}}' | ConvertFrom-Json
    $sql = (Rule-Predicate $shape) -join ' AND '
    if ($sql -notmatch 'method_calls' -or $sql -notmatch 'method_strings' -or $sql -notmatch 'return_descriptor') { throw 'Shape predicates were dropped.' }
    $typed = '{"kind":"method","descriptor":"Lfixture/A;->m([Ljava/lang/String;)V","paramTypes":["[Ljava/lang/String;"],"returnType":"V","paramCount":1,"methodShape":{"paramCount":2}}' | ConvertFrom-Json
    $typedSql = (Rule-Predicate $typed) -join ' AND '
    foreach ($expected in @("m.descriptor = 'Lfixture/A;->m([Ljava/lang/String;)V'",
            "m.param_descriptors = '[Ljava/lang/String;'", "m.return_descriptor = 'V'",
            'm.param_count = 1', 'm.param_count = 2')) {
        if (!$typedSql.Contains($expected)) { throw "Predicate was dropped: $expected" }
    }
    $classSql = (Rule-Predicate ('{"kind":"class","descriptor":"Lfixture/A;"}' | ConvertFrom-Json)) -join ' AND '
    if (!$classSql.Contains("m.class_descriptor = 'Lfixture/A;'")) { throw 'Class descriptor was dropped.' }
    foreach ($type in @('I', '[I', 'Ljava/lang/String;', '[[Ljava/lang/String;')) {
        if ((Type-Descriptor $type) -cne $type) { throw "Descriptor changed: $type" }
    }
    $parameters = '{"methodShape":{"params":{"count":[2,2],"positional":[{"typeShape":{"usingStrings":["entity"]}},{"type":"boolean"}]}}}' | ConvertFrom-Json
    $parameterSql = (Rule-Predicate $parameters) -join ' AND '
    foreach ($expected in @('m.param_count = 2', 'm.param_count >= 2', 'm.param_count <= 2',
            'mp0.ordinal = 0', 'mp1.ordinal = 1', 'mpm0.file_id = mp0.file_id',
            'mpm1.proto_idx = mp1.proto_idx', "mp1.descriptor = 'Z'", 'method_strings')) {
        if (!$parameterSql.Contains($expected)) { throw "Parameter condition was dropped: $expected" }
    }
    foreach ($json in @('{"methodShape":{"usingNumbers":[1]}}', '{"classShape":{"interfaces":["a"]}}',
            '{"methodShape":{"returnType":{"value":"a","match":"regex"}}}', '{"unexpected":true}',
            '{"kind":"constructor"}', '{"derive":{"from":"a","use":"unknown"}}',
            '{"methodShape":{"params":{"positional":[{"annotations":["LAnn;"]}]}}}',
            '{"methodShape":{"params":{"count":[2,1]}}}')) {
        $rejected = $false
        try { $null = Rule-Predicate ($json | ConvertFrom-Json) } catch { $rejected = $true }
        if (!$rejected) { throw "Unsupported condition accepted: $json" }
    }
    Write-Host "PASS current rule compiler contract: $checked rules; unsupported conditions rejected. No host/runtime verification performed."
    exit 0
}
if ($VersionCode -le 0) { throw 'VersionCode must be positive.' }
if (!$RulesFile) { $RulesFile = Join-Path $PSScriptRoot "../app/src/main/assets/anchors/$HostId.json" }
foreach ($file in @($RulesFile, $CacheFile, $DexSql)) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "File not found: $file" }
}
$set = Get-Content -LiteralPath $RulesFile -Raw -Encoding UTF8 | ConvertFrom-Json
if ($set.hostId -ne $HostId) { throw 'Host and rules do not match.' }

$selected = [ordered]@{}
foreach ($rule in $set.rules) {
    $min = if ($null -eq $rule.minVersionCode) { 1L } else { [long]$rule.minVersionCode }
    $max = if ($null -eq $rule.maxVersionCode) { [long]::MaxValue } else { [long]$rule.maxVersionCode }
    if ($min -le 0 -or $max -lt $min) { throw "Invalid version range: $($rule.id)" }
    if ($VersionCode -lt $min -or $VersionCode -gt $max) { continue }
    $width = if ($null -eq $rule.minVersionCode -and $null -eq $rule.maxVersionCode) {
        [long]::MaxValue
    } else { $max - $min }
    $old = $selected[$rule.id]
    if ($null -eq $old -or $width -lt $old.Width) {
        $selected[$rule.id] = @{ Width = $width; Rule = $rule }
    } elseif ($width -eq $old.Width) {
        $selected[$rule.id] = @{ Width = $width; Rule = $null }
    }
}

$plans = @(foreach ($id in $selected.Keys) {
    $rule = $selected[$id].Rule
    $hits = $null
    $state = 'error'
    $detail = ''
    $sql = $null
    $predicate = ''
    $isClass = $false
    if ($null -eq $rule) {
        $state = 'conflict'
    } elseif (!(Has-Anchor $rule)) {
        $state = if ($rule.derive) { 'derive_pending' } else { 'unanchored' }
    } else {
        try {
            $where = @(Rule-Predicate $rule)
            $isClass = $rule.kind -eq 'class'
            $target = if ($isClass) { 'm.class_descriptor' } else { 'm.descriptor' }
            $predicate = $where -join ' AND '
            $sql = "SELECT count(DISTINCT $target) AS hits FROM methods m WHERE $predicate"
            $state = 'pending'
        } catch { $state = 'unsupported'; $detail = $_.ToString() }
    }
    [pscustomobject]@{ host = $HostId; version_code = $VersionCode; rules_version = $set.rulesVersion;
        rule_id = $id; hits = $hits; status = $state; detail = $detail;
        Sql = $sql; Predicate = $predicate; IsClass = $isClass; All = [bool]$rule.all;
        stage = 'offline_candidates'; runtime = 'not_run'; feature = 'not_run'; Rule = $rule }
})
$queries = @($plans | Where-Object { $_.Sql })
if ($queries.Count) {
    Write-Host "Checking $($queries.Count) current anchors in bounded DexSQL query batches..."
    try {
        $counts = @(Count-Queries @($queries.Sql))
        for ($i = 0; $i -lt $queries.Count; $i++) {
            $plan = $queries[$i]
            $plan.hits = $counts[$i]
            $plan.status = if ($plan.hits -eq 0) { 'missing' }
                elseif ($plan.hits -eq 1 -or (!$plan.IsClass -and $plan.All)) { 'pass' }
                else { 'ambiguous' }
        }
        $ambiguous = @($queries | Where-Object { $_.status -eq 'ambiguous' -and !$_.IsClass })
        if ($ambiguous.Count) {
            $concrete = '(m.access_flags & 1024) = 0 AND m.class_descriptor IN ' +
                    '(SELECT descriptor FROM classes WHERE (access_flags & 1536) = 0)'
            $extra = foreach ($plan in $ambiguous) {
                "SELECT count(DISTINCT m.descriptor) AS hits FROM methods m WHERE $($plan.Predicate) AND $concrete"
                "SELECT count(DISTINCT m.descriptor) AS hits FROM methods m WHERE $($plan.Predicate) AND (m.access_flags & 1024) = 0"
            }
            $converged = @(Count-Queries @($extra))
            for ($i = 0; $i -lt $ambiguous.Count; $i++) {
                if ($converged[2 * $i] -eq 1 -or
                        ($converged[2 * $i] -eq 0 -and $converged[2 * $i + 1] -eq 1)) {
                    $ambiguous[$i].hits = 1L
                    $ambiguous[$i].status = 'pass'
                    $ambiguous[$i].detail = 'converged to concrete implementation/method'
                    $extraFilter = if ($converged[2 * $i] -eq 1) { $concrete } else { '(m.access_flags & 1024) = 0' }
                    $ambiguous[$i].Predicate += ' AND ' + $extraFilter
                }
            }
        }
    } catch {
        foreach ($plan in $queries) { $plan.status = 'error'; $plan.detail = $_.ToString() }
    }
}
# Only unresolved direct branches use a derived fallback.
for ($round = 0; $round -lt $plans.Count; $round++) {
    $changed = $false
    foreach ($plan in $plans) {
        if (!$plan.Rule.derive -or $plan.status -in @('pass', 'unsupported', 'error', 'conflict', 'derived_checked')) { continue }
        $upstream = $plans | Where-Object { $_.rule_id -eq $plan.Rule.derive.from -and $_.status -eq 'pass' -and $_.hits -eq 1 -and !$_.IsClass } | Select-Object -First 1
        if (!$upstream) { continue }
        try {
            $plan.Predicate = (Derived-Predicate $plan.Rule $upstream) -join ' AND '
            $plan.hits = @(Count-Queries @("SELECT count(DISTINCT m.descriptor) AS hits FROM methods m WHERE $($plan.Predicate)"))[0]
            $plan.status = if ($plan.hits -eq 1 -or ($plan.All -and $plan.hits -gt 0)) { 'pass' }
                elseif ($plan.hits -eq 0) { 'missing' } else { 'ambiguous' }
            $plan.detail = "derived via $($plan.Rule.derive.from); runtime reflection not run"
            $plan.Rule = $null
            $changed = $true
        } catch { $plan.status = 'unsupported'; $plan.detail = $_.ToString() }
    }
    if (!$changed) { break }
}
$results = @($plans | Select-Object host, version_code, rules_version, stage, rule_id, hits, status, detail, runtime, feature)
if (!$results.Count) { throw 'No applicable rules.' }
if ($Report) { $results | Export-Csv -LiteralPath $Report -NoTypeInformation -Encoding UTF8 }
$results | Format-Table rule_id, hits, status, detail -AutoSize | Out-Host
$failed = @($results | Where-Object { $_.status -ne 'pass' })
$unanchored = @($results | Where-Object { $_.status -eq 'unanchored' }).Count
Write-Host "Checks: $($results.Count); failures: $($failed.Count); unanchored: $unanchored"
if ($unanchored) { Write-Warning 'Unanchored rules are incomplete checks, not passes.' }
Write-Host 'Offline DEX candidates only. Runtime descriptor reflection and feature/device acceptance: not run.'
if ($failed.Count) { exit 1 }
exit 0
