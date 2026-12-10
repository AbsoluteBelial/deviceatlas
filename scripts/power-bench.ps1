<#
.SYNOPSIS
    DeviceAtlas 自动化功耗验收脚本（纯只读采样，前台 60s / 后台 60s，含可见性与锁屏有效性校验）
.DESCRIPTION
    通过 ADB 对连接真机执行纯只读功耗与发热指标采集：
      - 绝不修改手机系统设置、模块或温控；
      - 绝不执行全局 `dumpsys batterystats --reset`（纯只读采集起止快照）；
      - 前台样本严格核对亮屏未锁屏且 com.atlas.deviceinfo 确实处于顶层可见窗口，否则标 `valid=False` 并记录原因；
      - 后台样本核对进程存活且不在顶层前台，否则标 `valid=False`。
    采集指标：
      - App 进程 CPU 时间增量（秒）及占单核百分比（/proc/<pid>/stat utime+stime）
      - App 关联 Root 常驻 shell（su/sh 子孙进程）CPU 时间增量与进程数
      - 壳温（skin-msm-therm）与电池温度（首/末/均/峰，°C）、屏幕亮灭、锁屏状态、顶层可见状态、USB 供电
      - 电池电流（mA）、电压（mV）、电量计数（charge_counter μAh）与估算整机功率（W）
      - 进程内存 PSS / RSS（MB）
      - dumpsys batterystats com.atlas.deviceinfo 只读起止 CPU / 估算耗电 / WakeLock 摘要
    输出结构化 CSV：
      - <OutDir>/power-bench-summary.csv（追加模式，便于 v2.1.0 与 v2.2.0 同表对比）
      - <OutDir>/power-bench-samples-<Label>-<timestamp>.csv（逐点明细）
#>
[CmdletBinding()]
param(
    [string]$Label = "v2.1.0-baseline",
    [int]$DurationSeconds = 60,
    [int]$SampleIntervalSeconds = 10,
    [ValidateSet("both", "foreground", "background")]
    [string]$Phase = "both",
    [string]$OutDir = "",
    [string]$Serial = "",
    [string]$AdbPath = "",
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$')]
    [string]$PackageName = "com.atlas.deviceinfo"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$MainActivity = "$PackageName/com.atlas.deviceinfo.MainActivity"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot  = (Resolve-Path (Join-Path $ScriptDir "..")).Path
if (-not $OutDir) {
    $OutDir = Join-Path $RepoRoot "diagnostics\power-bench"
}
if (-not (Test-Path $OutDir)) {
    New-Item -ItemType Directory -Path $OutDir -Force | Out-Null
}

# 定位 adb
if (-not $AdbPath) {
    $AdbPath = "adb"
    if ($env:ANDROID_HOME) {
        $candidate = Join-Path $env:ANDROID_HOME "platform-tools\adb.exe"
        if (Test-Path -LiteralPath $candidate -PathType Leaf) {
            $AdbPath = $candidate
        }
    }
}

function Invoke-Adb {
    param([string[]]$AdbArgs)
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $fullArgs = @()
        if ($Serial) { $fullArgs += @("-s", $Serial) }
        $fullArgs += $AdbArgs
        $out = & $AdbPath @fullArgs 2>&1
        if ($LASTEXITCODE -ne 0) {
            throw "ADB 命令失败 ($($fullArgs -join ' ')): $((($out | ForEach-Object { "$_" }) -join "`n"))"
        }
        return (($out | ForEach-Object { "$_" }) -join "`n").Trim()
    } finally {
        $ErrorActionPreference = $prevEap
    }
}

function Invoke-AdbShellQuiet {
    param([string]$Cmd)
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $fullArgs = @()
        if ($Serial) { $fullArgs += @("-s", $Serial) }
        $fullArgs += @("shell", $Cmd)
        $out = & $AdbPath @fullArgs 2>&1
        return (($out | ForEach-Object { "$_" }) -join "`n").Trim()
    } finally {
        $ErrorActionPreference = $prevEap
    }
}

function Invoke-AdbRootScript {
    param([string]$ScriptText, [bool]$UseSu)
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $lf = $ScriptText -replace "`r`n", "`n"
        $fullArgs = @()
        if ($Serial) { $fullArgs += @("-s", $Serial) }
        if ($UseSu) {
            $fullArgs += @("shell", "su")
        } else {
            $fullArgs += @("shell", "sh")
        }
        $out = $lf | & $AdbPath @fullArgs 2>&1
        return (($out | ForEach-Object { "$_" }) -join "`n").Trim()
    } finally {
        $ErrorActionPreference = $prevEap
    }
}

# 1. 检查设备连接与版本元信息
$devicesRaw = Invoke-Adb -AdbArgs @("devices")
$onlineDevices = @($devicesRaw -split "`r?`n" | Where-Object { $_ -match '\tdevice$' })
if ($onlineDevices.Count -eq 0) {
    throw "未检测到已连接的 ADB 设备。输出：`n$devicesRaw"
}
if ($onlineDevices.Count -gt 1 -and (-not $Serial)) {
    throw "检测到多台设备，请使用 -Serial 指定目标设备。`n$devicesRaw"
}

$deviceModel = Invoke-AdbShellQuiet "getprop ro.product.model"
$deviceCode  = Invoke-AdbShellQuiet "getprop ro.product.device"
$androidVer  = Invoke-AdbShellQuiet "getprop ro.build.version.release"

$pkgDump = Invoke-AdbShellQuiet "dumpsys package $PackageName"
$verName = if ($pkgDump -match 'versionName=([^\s]+)') { $Matches[1] } else { "unknown" }
$verCode = if ($pkgDump -match 'versionCode=(\d+)')    { $Matches[1] } else { "unknown" }
$appUid  = if ($pkgDump -match 'appId=(\d+)') {
    $Matches[1]
} elseif ($pkgDump -match 'userId=(\d+)') {
    $Matches[1]
} else { "" }

$user0Pkg  = Invoke-AdbShellQuiet "pm list packages --user 0 $PackageName"
$user10Pkg = Invoke-AdbShellQuiet "pm list packages --user 10 $PackageName"
$installedUser0  = $user0Pkg -match "package:$PackageName"
$installedUser10 = $user10Pkg -match "package:$PackageName"
if (-not $installedUser0) {
    throw "主空间 (User 0) 未安装 $PackageName，请先使用 adb install -r --user 0 安装。"
}

$canSu = (Invoke-AdbShellQuiet "su -c id 2>/dev/null") -match 'uid=0'
$clkTckRaw = Invoke-AdbShellQuiet "getconf CLK_TCK 2>/dev/null"
$clkTck = 100
if ($clkTckRaw -match '^\d+$') { $clkTck = [int]$clkTckRaw }

# 查找 skin-msm-therm 节点路径
$skinFinder = @'
for z in /sys/class/thermal/thermal_zone*; do
  read -r t < "$z/type" 2>/dev/null || continue
  if [ "$t" = "skin-msm-therm" ]; then echo "$z/temp"; break; fi
done
'@
$skinThermalPath = (Invoke-AdbRootScript -ScriptText $skinFinder -UseSu $canSu).Trim()

Write-Host "[PowerBench] 设备=$deviceModel ($deviceCode) Android $androidVer | App=v$verName ($verCode) UID=$appUid | User10误装=$installedUser10 | adbSu=$canSu | skinPath=$skinThermalPath" -ForegroundColor Cyan

function Read-FastSample {
    param([int]$AppPid, [bool]$IncludeMem)
    $memLine = if ($IncludeMem) { 'dumpsys meminfo ' + $AppPid + ' 2>/dev/null | grep -E "TOTAL PSS:|TOTAL RSS:" | head -n 4' } else { '' }
    $script = @"
APP_PID=$AppPid
APP_STAT=`$(cat /proc/`$APP_PID/stat 2>/dev/null)
echo "APP_STAT=`$APP_STAT"
KIDS=`$(ps -Ao pid,ppid 2>/dev/null | awk -v root="`$APP_PID" '
  NR>1 { p[`$1]=`$2 }
  END {
    for (pid in p) {
      cur=p[pid]; depth=0
      while (cur != "" && cur != "0" && cur != "1" && depth < 6) {
        if (cur == root) { print pid; break }
        cur=p[cur]; depth++
      }
    }
  }')
ROOT_TICKS=0
ROOT_COUNT=0
for kp in `$KIDS; do
  st=`$(cat "/proc/`$kp/stat" 2>/dev/null) || continue
  rest=`${st#*) }
  t=`$(echo "`$rest" | awk '{print `$12 + `$13}')
  ROOT_TICKS=`$((ROOT_TICKS + t))
  ROOT_COUNT=`$((ROOT_COUNT + 1))
done
echo "ROOT_COUNT=`$ROOT_COUNT"
echo "ROOT_TICKS=`$ROOT_TICKS"
SKIN_VAL=""
if [ -n "$skinThermalPath" ]; then read -r SKIN_VAL < "$skinThermalPath" 2>/dev/null; fi
echo "SKIN_RAW=`$SKIN_VAL"
CURR_VAL=""; read -r CURR_VAL < /sys/class/power_supply/battery/current_now 2>/dev/null
VOLT_VAL=""; read -r VOLT_VAL < /sys/class/power_supply/battery/voltage_now 2>/dev/null
BATT_T="";   read -r BATT_T   < /sys/class/power_supply/battery/temp 2>/dev/null
CHG_CNT="";  read -r CHG_CNT  < /sys/class/power_supply/battery/charge_counter 2>/dev/null
echo "CURR_RAW=`$CURR_VAL"
echo "VOLT_RAW=`$VOLT_VAL"
echo "BATT_T_RAW=`$BATT_T"
echo "CHG_CNT_RAW=`$CHG_CNT"
WAKE=`$(dumpsys power 2>/dev/null | grep -m1 "mWakefulness=" | sed 's/.*mWakefulness=//')
echo "WAKE=`$WAKE"
KG_LINE=`$(dumpsys window policy 2>/dev/null | grep -E "showing=|isKeyguardLocked=|mShowingLockscreen=" | head -n 4 | tr '\n' ' ')
echo "KG_LINE=`$KG_LINE"
FOCUS=`$(dumpsys window displays 2>/dev/null | grep -E "mCurrentFocus=|mFocusedApp=" | head -n 2 | tr '\n' ' ')
echo "FOCUS=`$FOCUS"
TOP_ACT=`$(dumpsys activity activities 2>/dev/null | grep -m1 "topResumedActivity=" | tr '\n' ' ')
echo "TOP_ACT=`$TOP_ACT"
USB_PWR=`$(dumpsys battery 2>/dev/null | grep -E "USB powered:|AC powered:" | tr '\n' ' ')
echo "USB_PWR=`$USB_PWR"
$memLine
"@
    $raw = Invoke-AdbRootScript -ScriptText $script -UseSu $canSu

    $appTicks = -1L
    if ($raw -match 'APP_STAT=\d+\s+\([^)]+\)\s+([^\r\n]+)') {
        $fields = $Matches[1].Trim() -split '\s+'
        if ($fields.Count -ge 13) {
            $appTicks = [long]$fields[11] + [long]$fields[12]
        }
    }
    $rootTicks = 0L
    $rootCount = 0
    if ($raw -match 'ROOT_TICKS=(\d+)') { $rootTicks = [long]$Matches[1] }
    if ($raw -match 'ROOT_COUNT=(\d+)') { $rootCount = [int]$Matches[1] }

    $skinC = $null
    if ($raw -match 'SKIN_RAW=(-?\d+(?:\.\d+)?)') {
        $sv = [double]$Matches[1]
        $skinC = [math]::Round($(if ([math]::Abs($sv) -gt 200) { $sv / 1000.0 } else { $sv }), 2)
    }

    $battC = $null
    if ($raw -match 'BATT_T_RAW=(-?\d+(?:\.\d+)?)') {
        $bv = [double]$Matches[1]
        $battC = [math]::Round($(if ([math]::Abs($bv) -gt 200) { $bv / 10.0 } else { $bv }), 2)
    }

    $currMa = 0
    if ($raw -match 'CURR_RAW=(-?\d+)') {
        $cv = [long]$Matches[1]
        $currMa = if ([math]::Abs($cv) -gt 20000) { [int]([math]::Round($cv / 1000.0)) } else { [int]$cv }
    }

    $voltMv = 0
    if ($raw -match 'VOLT_RAW=(\d+)') {
        $vv = [long]$Matches[1]
        $voltMv = if ($vv -gt 100000) { [int]([math]::Round($vv / 1000.0)) } else { [int]$vv }
    }
    $powerW = [math]::Round(([math]::Abs($currMa) * $voltMv) / 1000000.0, 3)

    $chgUah = $null
    if ($raw -match 'CHG_CNT_RAW=(\d+)') { $chgUah = [long]$Matches[1] }

    $screenOn = ($raw -match 'WAKE=Awake')
    $kgLine = if ($raw -match 'KG_LINE=([^\r\n]*)') { $Matches[1] } else { "" }
    $keyguardLocked = ($kgLine -match 'showing=true' -or $kgLine -match 'isKeyguardLocked=true' -or $kgLine -match 'mShowingLockscreen=true')
    $focusLine = if ($raw -match 'FOCUS=([^\r\n]*)') { $Matches[1] } else { "" }
    $topActLine = if ($raw -match 'TOP_ACT=([^\r\n]*)') { $Matches[1] } else { "" }
    $inTopActivity = ($focusLine -match [regex]::Escape($PackageName)) -or ($topActLine -match [regex]::Escape($PackageName))
    # 真正前台可见：必须亮屏 + 未锁屏 + 顶层焦点/Activity 为 DeviceAtlas
    $appVisible = ($screenOn -and (-not $keyguardLocked) -and $inTopActivity)

    $usbPowered = ($raw -match 'USB powered:\s*true' -or $raw -match 'AC powered:\s*true')

    $pssMb = $null
    $rssMb = $null
    if ($raw -match 'TOTAL PSS:\s*(\d+)') { $pssMb = [math]::Round(([double]$Matches[1]) / 1024.0, 1) }
    if ($raw -match 'TOTAL RSS:\s*(\d+)') { $rssMb = [math]::Round(([double]$Matches[1]) / 1024.0, 1) }

    return [pscustomobject]@{
        AppTicks       = $appTicks
        RootTicks      = $rootTicks
        RootCount      = $rootCount
        SkinTempC      = $skinC
        BattTempC      = $battC
        CurrentMa      = $currMa
        VoltageMv      = $voltMv
        PowerW         = $powerW
        ChargeUah      = $chgUah
        ScreenOn       = $screenOn
        KeyguardLocked = $keyguardLocked
        InTopActivity  = $inTopActivity
        AppVisible     = $appVisible
        UsbPowered     = $usbPowered
        PssMb          = $pssMb
        RssMb          = $rssMb
    }
}

function Read-BatteryStatsMetrics {
    param([string]$UidNum)
    # 纯只读查询（绝不执行 --reset）
    $raw = Invoke-AdbShellQuiet "dumpsys batterystats $PackageName"
    $estMah = ""
    $uidTag = ""
    if ($UidNum -match '^\d+$') {
        $appId = [int]$UidNum % 100000
        if ($appId -ge 10000) { $uidTag = "u0a$($appId - 10000)" }
    }
    if ($uidTag -and $raw -match "Uid $uidTag\s*:\s*([0-9.]+)") {
        $estMah = $Matches[1]
    }
    $cpuTimeLine  = if ($raw -match 'Total cpu time:\s*([^\r\n]+)') { $Matches[1].Trim() } else { "" }
    $fgTimeLine   = if ($raw -match 'Foreground activities:\s*([^\r\n]+)') { $Matches[1].Trim() } else { "" }
    $wakelockLine = if ($raw -match 'Total partial wakelock time:\s*([^\r\n]+)') { $Matches[1].Trim() } else { "" }

    return [pscustomobject]@{
        EstimatedPowerMah = $estMah
        TotalCpuTime      = $cpuTimeLine
        ForegroundTime    = $fgTimeLine
        PartialWakelock   = $wakelockLine
    }
}

function Run-BenchPhase {
    param(
        [string]$PhaseName,
        [System.Collections.Generic.List[object]]$SamplesList
    )
    Write-Host ""
    Write-Host "[PowerBench] >>> 开始阶段: $PhaseName (${DurationSeconds}s，纯只读不重置 batterystats)" -ForegroundColor Yellow

    Invoke-AdbShellQuiet "am start --user 0 -n $MainActivity" | Out-Null
    Start-Sleep -Seconds 3

    if ($PhaseName -eq "background") {
        Invoke-AdbShellQuiet "input keyevent KEYCODE_HOME" | Out-Null
        Start-Sleep -Seconds 3
    }

    $pidRaw = Invoke-AdbShellQuiet "pidof $PackageName"
    $appPid = 0
    if ($pidRaw -match '(\d+)') { $appPid = [int]$Matches[1] }
    if ($appPid -le 0) {
        throw "阶段 $PhaseName 无法获取 $PackageName PID"
    }

    $startBstats = Read-BatteryStatsMetrics -UidNum $appUid
    $startWall   = Get-Date
    $first       = Read-FastSample -AppPid $appPid -IncludeMem $true

    $skinList  = New-Object System.Collections.Generic.List[double]
    $battList  = New-Object System.Collections.Generic.List[double]
    $powerList = New-Object System.Collections.Generic.List[double]
    $pssList   = New-Object System.Collections.Generic.List[double]
    $rssList   = New-Object System.Collections.Generic.List[double]
    $reasons   = New-Object System.Collections.Generic.HashSet[string]
    $maxRootCount = $first.RootCount
    $lastSample = $first

    function Record-ValidityChecks {
        param($SampleObj, [string]$PhaseTag)
        if ($PhaseTag -eq "foreground") {
            if (-not $SampleObj.ScreenOn)        { [void]$reasons.Add("screen_off") }
            if ($SampleObj.KeyguardLocked)       { [void]$reasons.Add("keyguard_locked") }
            if (-not $SampleObj.InTopActivity)   { [void]$reasons.Add("not_top_foreground") }
        } else {
            if ($SampleObj.AppVisible)           { [void]$reasons.Add("app_visible_during_background") }
        }
    }

    Record-ValidityChecks -SampleObj $first -PhaseTag $PhaseName

    $SamplesList.Add([pscustomobject]@{
        timestamp       = $startWall.ToString("yyyy-MM-dd HH:mm:ss")
        label           = $Label
        version_name    = $verName
        version_code    = $verCode
        phase           = $PhaseName
        elapsed_s       = 0
        app_pid         = $appPid
        root_proc_cnt   = $first.RootCount
        screen_on       = $first.ScreenOn
        keyguard_locked = $first.KeyguardLocked
        app_visible     = $first.AppVisible
        skin_temp_c     = $first.SkinTempC
        batt_temp_c     = $first.BattTempC
        current_ma      = $first.CurrentMa
        voltage_mv      = $first.VoltageMv
        power_w         = $first.PowerW
        pss_mb          = $first.PssMb
        rss_mb          = $first.RssMb
    })
    if ($null -ne $first.SkinTempC) { $skinList.Add($first.SkinTempC) }
    if ($null -ne $first.BattTempC) { $battList.Add($first.BattTempC) }
    $powerList.Add($first.PowerW)
    if ($null -ne $first.PssMb) { $pssList.Add($first.PssMb) }
    if ($null -ne $first.RssMb) { $rssList.Add($first.RssMb) }
    Write-Host ("  [  0.0s] screenOn={0} locked={1} visible={2} skin={3}C batt={4}C curr={5}mA pwr={6}W pss={7}MB rootProcs={8}" -f $first.ScreenOn, $first.KeyguardLocked, $first.AppVisible, $first.SkinTempC, $first.BattTempC, $first.CurrentMa, $first.PowerW, $first.PssMb, $first.RootCount)

    while ($true) {
        $elapsed = ((Get-Date) - $startWall).TotalSeconds
        $remaining = $DurationSeconds - $elapsed
        if ($remaining -le 0.3) { break }
        $sleepSec = [math]::Min($SampleIntervalSeconds, [math]::Ceiling($remaining))
        Start-Sleep -Seconds $sleepSec

        $now = Get-Date
        $elapsedNow = [math]::Round(($now - $startWall).TotalSeconds, 1)
        $isFinal = ($DurationSeconds - $elapsedNow) -le 0.5
        $sample = Read-FastSample -AppPid $appPid -IncludeMem $isFinal
        $lastSample = $sample
        if ($sample.RootCount -gt $maxRootCount) { $maxRootCount = $sample.RootCount }
        Record-ValidityChecks -SampleObj $sample -PhaseTag $PhaseName

        $SamplesList.Add([pscustomobject]@{
            timestamp       = $now.ToString("yyyy-MM-dd HH:mm:ss")
            label           = $Label
            version_name    = $verName
            version_code    = $verCode
            phase           = $PhaseName
            elapsed_s       = $elapsedNow
            app_pid         = $appPid
            root_proc_cnt   = $sample.RootCount
            screen_on       = $sample.ScreenOn
            keyguard_locked = $sample.KeyguardLocked
            app_visible     = $sample.AppVisible
            skin_temp_c     = $sample.SkinTempC
            batt_temp_c     = $sample.BattTempC
            current_ma      = $sample.CurrentMa
            voltage_mv      = $sample.VoltageMv
            power_w         = $sample.PowerW
            pss_mb          = $sample.PssMb
            rss_mb          = $sample.RssMb
        })
        if ($null -ne $sample.SkinTempC) { $skinList.Add($sample.SkinTempC) }
        if ($null -ne $sample.BattTempC) { $battList.Add($sample.BattTempC) }
        $powerList.Add($sample.PowerW)
        if ($null -ne $sample.PssMb) { $pssList.Add($sample.PssMb) }
        if ($null -ne $sample.RssMb) { $rssList.Add($sample.RssMb) }
        Write-Host ("  [{0,5:N1}s] screenOn={1} locked={2} visible={3} skin={4}C batt={5}C curr={6}mA pwr={7}W pss={8}MB rootProcs={9}" -f $elapsedNow, $sample.ScreenOn, $sample.KeyguardLocked, $sample.AppVisible, $sample.SkinTempC, $sample.BattTempC, $sample.CurrentMa, $sample.PowerW, $sample.PssMb, $sample.RootCount)
    }

    $endWall   = Get-Date
    $actualSec = [math]::Round(($endWall - $startWall).TotalSeconds, 2)
    $endPidRaw = Invoke-AdbShellQuiet "pidof $PackageName"
    $endPid    = if ($endPidRaw -match '(\d+)') { [int]$Matches[1] } else { 0 }
    if ($endPid -ne $appPid) {
        [void]$reasons.Add("pid_changed_or_died")
    }
    $endBstats = Read-BatteryStatsMetrics -UidNum $appUid

    $isValid = ($reasons.Count -eq 0)
    $invalidReasonStr = if ($isValid) { "" } else { ($reasons | Sort-Object) -join ";" }

    $deltaAppTicks  = if ($first.AppTicks -ge 0 -and $lastSample.AppTicks -ge $first.AppTicks) { $lastSample.AppTicks - $first.AppTicks } else { -1L }
    $deltaAppCpuSec = if ($deltaAppTicks -ge 0) { [math]::Round($deltaAppTicks / [double]$clkTck, 3) } else { $null }
    $appCpuPct1Core = if ($null -ne $deltaAppCpuSec -and $actualSec -gt 0) { [math]::Round(($deltaAppCpuSec / $actualSec) * 100.0, 2) } else { $null }

    $deltaRootTicks  = if ($lastSample.RootTicks -ge $first.RootTicks) { $lastSample.RootTicks - $first.RootTicks } else { 0L }
    $deltaRootCpuSec = [math]::Round($deltaRootTicks / [double]$clkTck, 3)
    $rootCpuPct1Core = if ($actualSec -gt 0) { [math]::Round(($deltaRootCpuSec / $actualSec) * 100.0, 2) } else { 0 }

    $skinStart = if ($skinList.Count -gt 0) { $skinList[0] } else { $null }
    $skinEnd   = if ($skinList.Count -gt 0) { $skinList[$skinList.Count - 1] } else { $null }
    $skinAvg   = if ($skinList.Count -gt 0) { [math]::Round(($skinList | Measure-Object -Average).Average, 2) } else { $null }
    $skinMax   = if ($skinList.Count -gt 0) { ($skinList | Measure-Object -Maximum).Maximum } else { $null }
    $battAvg   = if ($battList.Count -gt 0) { [math]::Round(($battList | Measure-Object -Average).Average, 2) } else { $null }
    $powerAvg  = if ($powerList.Count -gt 0) { [math]::Round(($powerList | Measure-Object -Average).Average, 3) } else { $null }
    $pssAvg    = if ($pssList.Count -gt 0) { [math]::Round(($pssList | Measure-Object -Average).Average, 1) } else { $null }
    $rssAvg    = if ($rssList.Count -gt 0) { [math]::Round(($rssList | Measure-Object -Average).Average, 1) } else { $null }

    return [pscustomobject]@{
        timestamp                   = $endWall.ToString("yyyy-MM-dd HH:mm:ss")
        label                       = $Label
        device                      = "$deviceModel ($deviceCode)"
        android_version             = $androidVer
        version_name                = $verName
        version_code                = $verCode
        phase                       = $PhaseName
        valid                       = $isValid
        invalid_reason              = $invalidReasonStr
        duration_s                  = $actualSec
        app_pid                     = $appPid
        screen_on_start             = $first.ScreenOn
        screen_on_end               = $lastSample.ScreenOn
        keyguard_locked_start       = $first.KeyguardLocked
        keyguard_locked_end         = $lastSample.KeyguardLocked
        app_visible_start           = $first.AppVisible
        app_visible_end             = $lastSample.AppVisible
        usb_powered                 = $lastSample.UsbPowered
        app_cpu_s                   = $deltaAppCpuSec
        app_cpu_pct_1core           = $appCpuPct1Core
        root_shell_count_max        = $maxRootCount
        root_shell_cpu_s            = $deltaRootCpuSec
        root_shell_cpu_pct_1core    = $rootCpuPct1Core
        skin_temp_start_c           = $skinStart
        skin_temp_end_c             = $skinEnd
        skin_temp_avg_c             = $skinAvg
        skin_temp_max_c             = $skinMax
        batt_temp_avg_c             = $battAvg
        charge_uah_start            = $first.ChargeUah
        charge_uah_end              = $lastSample.ChargeUah
        device_power_avg_w          = $powerAvg
        app_pss_avg_mb              = $pssAvg
        app_rss_avg_mb              = $rssAvg
        batterystats_est_mah_start  = $startBstats.EstimatedPowerMah
        batterystats_est_mah_end    = $endBstats.EstimatedPowerMah
        batterystats_cpu_time_start = $startBstats.TotalCpuTime
        batterystats_cpu_time_end   = $endBstats.TotalCpuTime
        batterystats_fg_time_end    = $endBstats.ForegroundTime
        batterystats_wakelock_end   = $endBstats.PartialWakelock
        user10_installed            = $installedUser10
        adb_su_available            = $canSu
    }
}

$runStamp    = (Get-Date).ToString("yyyyMMdd-HHmmss")
$samplesList = New-Object System.Collections.Generic.List[object]
$summaryRows = New-Object System.Collections.Generic.List[object]

$phases = switch ($Phase) {
    "both"       { @("foreground", "background") }
    "foreground" { @("foreground") }
    "background" { @("background") }
}

foreach ($p in $phases) {
    $row = Run-BenchPhase -PhaseName $p -SamplesList $samplesList
    $summaryRows.Add($row)
}

$summaryCsv = Join-Path $OutDir "power-bench-summary.csv"
$samplesCsv = Join-Path $OutDir "power-bench-samples-$Label-$runStamp.csv"

$samplesList | Export-Csv -Path $samplesCsv -NoTypeInformation -Encoding UTF8
if (Test-Path $summaryCsv) {
    $summaryRows | Export-Csv -Path $summaryCsv -NoTypeInformation -Append -Encoding UTF8
} else {
    $summaryRows | Export-Csv -Path $summaryCsv -NoTypeInformation -Encoding UTF8
}

Write-Host ""
Write-Host "================ 功耗验收结果汇总 ================" -ForegroundColor Green
$summaryRows | Select-Object label, version_name, phase, valid, invalid_reason, duration_s, app_cpu_s, app_cpu_pct_1core, root_shell_cpu_s, skin_temp_avg_c, app_pss_avg_mb | Format-Table -AutoSize
Write-Host "汇总 CSV: $summaryCsv" -ForegroundColor Cyan
Write-Host "明细 CSV: $samplesCsv" -ForegroundColor Cyan
