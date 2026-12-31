# Requires a JDK 17+, the v160.8 desktop JAR and the matching Arc backend-headless.
# Run this file with PowerShell 7 on Windows. All game data goes to an isolated directory.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$ClientJar,
    [Parameter(Mandatory)][string]$ArcHeadless,
    [ValidateNotNullOrEmpty()][string]$MapPath,
    [ValidateNotNullOrEmpty()][string]$LegacyMap,
    [string]$RunDir,
    [string]$Cases = 'layout,check,handover,traffic,cap,territory,strikes,salvo,rings,crossfire,patrol,settle,serverSettle,reserve,reserveLive,reserveLarge,reserveWar,reserveBattle,reservePause,reserveDefeat,reserveSave,recover,geo,crossSave,heavyTravel,heavySave,lightTravel,lightSave,lostTarget,lateSave,guard,defense,battery1,battery3,battery4,battery6,beam0,beam1,beam2,beam4,screen1,screen3,resupply,oil,range,retarget,workshop,heavy,corridor,corridorSave,obstacle,front,demo,save,supply,income,buildOrders,treaty,signers,win',
    [switch]$Desktop,
    [ValidateSet('combat','peace','coast','defense','expiry','capture','reserve')][string[]]$Network = @(),
    [ValidateRange(1024,65535)][int]$Port = 36280,
    [ValidateSet(1,2,3,4,5,7,8,9,10,11,12,13,14,15,16,17)][int[]]$Rounds = @(),
    [switch]$ServerRules,
    [ValidateRange(5,90)][int]$Minutes = 42
)
$ErrorActionPreference = 'Stop'
if ($Port + $Network.Length - 1 -gt 65535) { throw 'Choose a lower initial port for these network scenarios.' }
$repository = (Resolve-Path -LiteralPath "$PSScriptRoot/../..").Path
$client = (Resolve-Path -LiteralPath $ClientJar).Path
$arc = (Resolve-Path -LiteralPath $ArcHeadless).Path
if ($LegacyMap) { $legacy = (Resolve-Path -LiteralPath $LegacyMap).Path }
if ($MapPath) { $sample = (Resolve-Path -LiteralPath $MapPath).Path }
if (!$RunDir) { $RunDir = "$repository/dist/261/check-$([guid]::NewGuid().ToString('N'))" }
$work = [IO.Path]::GetFullPath($RunDir, $PWD.Path)
if (Test-Path -LiteralPath $work) { throw "Use a fresh directory for the run: $work" }
[IO.Directory]::CreateDirectory("$work/classes") | Out-Null
[IO.Directory]::CreateDirectory("$work/temp") | Out-Null
$java = (Get-Command java.exe).Source
$compiler = (Get-Command javac.exe).Source
$options = @("-Djava.io.tmpdir=$work/temp","-Dfirststrike.data=$work",'-Dfile.encoding=UTF-8',
    '-Duser.language=zh','-Duser.country=CN','-Xmx1100m','-XX:ActiveProcessorCount=3',
    '-cp',"$work/classes;$client;$arc")
$previous = @{}
foreach ($key in 'TEMP','TMP','SDL_AUDIODRIVER','ALSOFT_DRIVERS') {
    $previous[$key] = [Environment]::GetEnvironmentVariable($key)
}

# Pending balance PRs are scoped to the generated map. Never patch the checkout.
function New-FirstStrikeAssets {
    Copy-Item -LiteralPath "$repository/assets" -Destination "$work/assets" -Recurse
    $ceiling = $env:GIT_CEILING_DIRECTORIES
    try {
        # git apply must resolve paths in the copy even below a parent repository.
        $env:GIT_CEILING_DIRECTORIES = Split-Path -Parent $work
        foreach ($name in '263-59a23c8.patch','276-44c9138.patch') {
            $patch = Join-Path $PSScriptRoot $name
            & git -C $work -c core.autocrlf=false apply --no-index --check --reverse $patch 2>$null
            if ($LASTEXITCODE -eq 0) { continue }
            & git -C $work -c core.autocrlf=false apply --no-index $patch
            if ($LASTEXITCODE -ne 0) { throw "Reconcile upstream balance changes in $name" }
            & git -C $work -c core.autocrlf=false apply --no-index --check --reverse $patch
            if ($LASTEXITCODE -ne 0) { throw "Unapplied map overlay $name" }
        }
    } finally {
        $env:GIT_CEILING_DIRECTORIES = $ceiling
    }
}

function Invoke-FirstStrikeJava([string]$Name, [string[]]$Arguments) {
    & $java @options @Arguments *> "$work/$Name.log"
    $status = $LASTEXITCODE
    Get-Content -LiteralPath "$work/$Name.log" | Select-String '^(PASS |FAIL |ROUND |Wrote |LEGACY |EDITOR|PLAY PASS)' |
        ForEach-Object { Write-Output $_.Line }
    if ($status -ne 0) {
        Get-Content -LiteralPath "$work/$Name.log" -Tail 12
        throw "Failed $Name ($status). See $work/$Name.log"
    }
}

function Start-FirstStrikeProcess([string]$Log, [string[]]$Arguments) {
    $command = (($options + $Arguments) | ForEach-Object { '"' + $_ + '"' }) -join ' '
    Start-Process -FilePath $java -ArgumentList $command -WindowStyle Hidden -PassThru `
        -WorkingDirectory $repository -RedirectStandardOutput "$Log.log" -RedirectStandardError "$Log.err"
}

function Test-FirstStrikeNetwork([string]$Mode, [int]$LocalPort) {
    $out = "$work/$Mode"
    [IO.Directory]::CreateDirectory($out) | Out-Null
    $jobs = @{}
    try {
        $server = Start-FirstStrikeProcess "$out/server" @('FirstStrike','host',$sample,$LocalPort,$Mode)
        $jobs.server = $server
        for ($i=0; $i -lt 180; $i++) {
            if ($server.WaitForExit(350)) { throw "Host did not start. See $out/server.err" }
            if (Select-String -LiteralPath "$out/server.log" -Pattern '^HOST ready' -Quiet) { break }
        }
        if ($i -eq 180) { throw "No loopback host. See $out/server.log" }
        foreach ($seat in 'Alpha','Beta') {
            # Client initialization time varies. Count the late join from
            # the first confirmed human, not from starting two JVMs.
            $delay = 0
            if ($seat -eq 'Beta') {
                for ($i=0; $i -lt 180; $i++) {
                    if ($server.WaitForExit(350) -or $jobs.Alpha.HasExited) { throw "First pilot failed. See $out" }
                    if (Select-String -LiteralPath "$out/server.log" -Pattern '^HOST t=\d+ clients=1 players=1 ' -Quiet) { break }
                }
                if ($i -eq 180) { throw "Missing first pilot. See $out/server.log" }
                $delay = 3200
            }
            $jobs[$seat] = Start-FirstStrikeProcess "$out/$seat" @('FirstStrikePeer',"$out/$seat",$seat,$LocalPort,$delay,$Mode)
        }
        foreach ($name in 'server','Alpha','Beta') {
            $job = $jobs[$name]
            if (!$job.WaitForExit(325000)) { throw "Timeout. See $out/$name.log" }
            $job.Refresh()
            $result = Select-String -LiteralPath "$out/$name.log" -Pattern '^PASS (HOST|PEER)'
            if ($job.ExitCode -ne 0 -or !$result) {
                Get-Content -LiteralPath "$out/$name.err" -Tail 10
                throw "Network failure. See $out/$name.log"
            }
            Write-Output $result.Line
        }
    } finally {
        foreach ($job in $jobs.Values) {
            if (!$job.HasExited) { $job.Kill() }
            $job.Dispose()
        }
    }
}

Push-Location -LiteralPath $repository
try {
    $env:TEMP = $env:TMP = "$work/temp"
    $env:SDL_AUDIODRIVER = 'dummy'
    $env:ALSOFT_DRIVERS = 'null'
    $sources = (Get-ChildItem -LiteralPath $PSScriptRoot -Filter '*.java' -File).FullName
    & $compiler -encoding UTF-8 -cp "$client;$arc" -d "$work/classes" @sources
    if ($LASTEXITCODE -ne 0) { throw "Compilation failed" }
    if (!$MapPath) {
        New-FirstStrikeAssets
        $sample = "$work/first-strike.msav"
        Invoke-FirstStrikeJava 'build' @('FirstStrike','build',$sample)
    }
    Write-Output "Testing $sample ($((Get-FileHash -LiteralPath $sample).Hash))"
    if ($Cases) { Invoke-FirstStrikeJava 'checks' @('FirstStrike',$Cases,$sample) }
    if ($LegacyMap) { Invoke-FirstStrikeJava 'legacy' @('FirstStrike','legacy',$sample,$legacy) }
    if ($Desktop) {
        Invoke-FirstStrikeJava 'desktop' @('FirstStrikeDesktop',$sample,"$work/editor")
        Invoke-FirstStrikeJava 'reopen' @('FirstStrike','layout,demo',"$work/editor/editor.msav")
    }
    if ($Rounds.Length) {
        $mode = if ($ServerRules) { 'serverRounds' } else { 'rounds' }
        Invoke-FirstStrikeJava 'rounds' (@('FirstStrike',$mode,$sample,($Minutes*3600)) + $Rounds)
    }
    $nextPort = $Port
    foreach ($mode in $Network) {
        Test-FirstStrikeNetwork $mode $nextPort
        $nextPort++
    }
} finally {
    Pop-Location
    foreach ($key in $previous.Keys) { [Environment]::SetEnvironmentVariable($key,$previous[$key]) }
    Write-Output "Artifacts in $work"
}
