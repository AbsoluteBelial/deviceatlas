<#
.SYNOPSIS
    构建并验证 DeviceAtlas 的侧载 APK 或 Google Play AAB。
.DESCRIPTION
    APK 保留 v2/v3 验签、16 KB 对齐与 Island 安装命令。v2.1.0 和 v2.2.0 为受保护基线。
    AAB 验证上传证书、Bundle 结构、合并清单和 R8 映射，按版本归档 AAB、SHA-256 和 mapping.txt。
    Google Play 所需参数与签名配置见 docs/play-store/release.md。
    侧载 Release APK 使用 -ExpectedApkCertSha256 显式指定签名证书 SHA-256。
#>
[CmdletBinding()]
param(
    [string]$DistDir = "",
    [switch]$SkipTests,
    [switch]$Offline,
    [switch]$ForceOverwrite,
    [string]$JavaHome = "",
    [string]$AndroidHome = "",
    [ValidateSet("APK", "AAB")]
    [string]$Format = "APK",
    [switch]$PlayPreview,
    [string]$BundletoolPath = "",
    [string]$ExpectedUploadCertSha256 = "",
    [ValidatePattern("^[0-9a-fA-F]{64}$")]
    [string]$ExpectedApkCertSha256 = ""
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$ProtectedApkNames = @("DeviceAtlas-v2.1.0-release.apk", "DeviceAtlas-v2.2.0-release.apk")

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot  = (Resolve-Path (Join-Path $ScriptDir "..")).Path
$BuildKts  = Join-Path $RepoRoot "app\build.gradle.kts"

if (-not (Test-Path $BuildKts)) {
    throw "未找到 $BuildKts"
}

# 1. 读取版本号单一来源
$ktsContent = Get-Content -Path $BuildKts -Raw -Encoding UTF8
$verNameMatch = [regex]::Match($ktsContent, 'val\s+atlasVersionName\s*=\s*"([^"]+)"')
$verCodeMatch = [regex]::Match($ktsContent, 'val\s+atlasVersionCode\s*=\s*(\d+)')
if (-not $verNameMatch.Success -or -not $verCodeMatch.Success) {
    throw "无法从 $BuildKts 解析 atlasVersionName / atlasVersionCode"
}
$VersionName = $verNameMatch.Groups[1].Value
$VersionCode = [int]$verCodeMatch.Groups[1].Value
if ($VersionName -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]*$' -or $VersionCode -lt 1) {
    throw "版本号不能用于发版：v$VersionName / $VersionCode"
}
Write-Host "[Release] 版本单一来源: v$VersionName (versionCode=$VersionCode)" -ForegroundColor Cyan

# 2. 工具链环境
if (-not $JavaHome) {
    $JavaHome = $env:JAVA_HOME
}
if (-not $AndroidHome) {
    $AndroidHome = $env:ANDROID_HOME
}
if (-not $JavaHome -or -not (Test-Path -LiteralPath $JavaHome -PathType Container)) {
    throw "请设置 JAVA_HOME 或传入 -JavaHome，指向 JDK 17。"
}
if (-not $AndroidHome -or -not (Test-Path -LiteralPath $AndroidHome -PathType Container)) {
    throw "请设置 ANDROID_HOME 或传入 -AndroidHome，指向 Android SDK。"
}

$env:JAVA_HOME    = $JavaHome
$env:ANDROID_HOME = $AndroidHome

if (-not $DistDir) { $DistDir = Join-Path $RepoRoot "dist" }
$DistDir = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($DistDir)

function Invoke-NativeChecked {
    param([string]$Exe, [string[]]$Arguments)
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $out = & $Exe @Arguments 2>&1
        $code = $LASTEXITCODE
        return [pscustomobject]@{
            ExitCode = $code
            Text     = (($out | ForEach-Object { "$_" }) -join "`n")
        }
    } finally {
        $ErrorActionPreference = $prevEap
    }
}

function Invoke-ReleaseBuild {
    param([string]$Task, [string]$Distribution = "apk")
    $gradlew = Join-Path $RepoRoot "gradlew.bat"
    if (-not (Test-Path -LiteralPath $gradlew)) { throw "未找到 Gradle Wrapper：$gradlew" }
    $tasks = @()
    if (-not $SkipTests) { $tasks += ":app:testReleaseUnitTest" }
    $tasks += @($Task, "-PatlasDistribution=$Distribution", "--console=plain")
    if ($Offline) { $tasks += "--offline" }
    Push-Location $RepoRoot
    try {
        Write-Host "[Release] 执行 Gradle 任务: $($tasks -join ' ')" -ForegroundColor Cyan
        & $gradlew @tasks
        if ($LASTEXITCODE -ne 0) { throw "Gradle 构建失败（退出码 $LASTEXITCODE）" }
    } finally {
        Pop-Location
    }
}

function Find-Zipalign {
    $buildToolsRoot = Join-Path $AndroidHome "build-tools"
    $zipalign = Get-ChildItem -LiteralPath $buildToolsRoot -Directory |
        Sort-Object -Descending -Property { [version](($_.Name -split '-')[0]) } |
        ForEach-Object { Join-Path $_.FullName "zipalign.exe" } |
        Where-Object { Test-Path -LiteralPath $_ } |
        Select-Object -First 1
    if (-not $zipalign) { throw "未在 $buildToolsRoot 下找到 zipalign.exe。" }
    return $zipalign
}

function Assert-Arm64ElfAlignment {
    param([System.IO.Compression.ZipArchiveEntry]$Entry)
    $inputStream = $Entry.Open()
    $buffer = [System.IO.MemoryStream]::new()
    $reader = [System.IO.BinaryReader]::new($buffer)
    try {
        $inputStream.CopyTo($buffer)
        $buffer.Position = 0
        if ($buffer.Length -lt 64 -or $reader.ReadUInt32() -ne 0x464c457f -or
            $reader.ReadByte() -ne 2 -or $reader.ReadByte() -ne 1) {
            throw "不是小端 64 位 ELF：$($Entry.FullName)"
        }
        $buffer.Position = 18
        if ($reader.ReadUInt16() -ne 183) { throw "ELF 架构不是 AArch64：$($Entry.FullName)" }
        $buffer.Position = 32
        $headerOffset = $reader.ReadUInt64()
        $buffer.Position = 54
        $headerSize = $reader.ReadUInt16()
        $headerCount = $reader.ReadUInt16()
        if ($headerSize -ne 56 -or $headerOffset -lt 64 -or
            $headerOffset -gt ($buffer.Length - $headerSize * $headerCount)) {
            throw "ELF 程序头无效：$($Entry.FullName)"
        }
        $loads = 0
        for ($index = 0; $index -lt $headerCount; $index++) {
            $position = $headerOffset + $index * $headerSize
            $buffer.Position = $position
            if ($reader.ReadUInt32() -ne 1) { continue } # PT_LOAD
            $loads++
            $buffer.Position = $position + 8
            $fileOffset = $reader.ReadUInt64()
            $virtualAddress = $reader.ReadUInt64()
            $buffer.Position = $position + 48
            if ($reader.ReadUInt64() -lt 16384 -or ($fileOffset % 16384) -ne ($virtualAddress % 16384)) {
                throw "ELF LOAD 段未按 16 KB 对齐：$($Entry.FullName)"
            }
        }
        if ($loads -eq 0) { throw "ELF 缺少 LOAD 段：$($Entry.FullName)" }
    } finally {
        $reader.Dispose()
        $inputStream.Dispose()
    }
}

function Assert-GeneratedApkAlignment {
    param([string]$Java, [string]$Bundletool, [string]$Bundle)
    $config = Invoke-NativeChecked -Exe $Java -Arguments @("-jar", $Bundletool, "dump", "config", "--bundle=$Bundle")
    if ($config.ExitCode -ne 0 -or $config.Text -notmatch '\bPAGE_ALIGNMENT_16K\b') {
        throw "AAB 的 APK 分包配置未声明 PAGE_ALIGNMENT_16K：`n$($config.Text)"
    }
    $zipalign = Find-Zipalign
    $tempDir = Join-Path ([System.IO.Path]::GetTempPath()) ("atlas-apks-" + [guid]::NewGuid().ToString("N"))
    [System.IO.Directory]::CreateDirectory($tempDir) | Out-Null
    $apkSetPath = Join-Path $tempDir "bundle.apks"
    $apkPath = Join-Path $tempDir "split.apk"
    $apkSet = $null
    try {
        $built = Invoke-NativeChecked -Exe $Java -Arguments @("-jar", $Bundletool, "build-apks", "--bundle=$Bundle", "--output=$apkSetPath")
        if ($built.ExitCode -ne 0) { throw "bundletool build-apks 失败：`n$($built.Text)" }
        $apkSet = [System.IO.Compression.ZipFile]::OpenRead($apkSetPath)
        $checked = 0
        foreach ($split in $apkSet.Entries) {
            if ($split.Name -notlike "*.apk") { continue }
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile($split, $apkPath, $true)
            $apk = [System.IO.Compression.ZipFile]::OpenRead($apkPath)
            try {
                $libraries = @($apk.Entries | Where-Object { $_.FullName -match '^lib/[^/]+/.+\.so$' })
            } finally {
                $apk.Dispose()
            }
            if (-not $libraries.Count) { continue }
            if (@($libraries | Where-Object { $_.Length -ne $_.CompressedLength }).Count) {
                throw "生成的 APK 压缩了原生库：$($split.FullName)"
            }
            $aligned = Invoke-NativeChecked -Exe $zipalign -Arguments @("-c", "-P", "16", "4", $apkPath)
            if ($aligned.ExitCode -ne 0) { throw "APK 分包未按 16 KB 对齐：$($split.FullName)`n$($aligned.Text)" }
            $checked++
        }
        if ($checked -eq 0) { throw "bundletool 生成的 APK 中未找到应交付的原生库。" }
        return $checked
    } finally {
        if ($apkSet) { $apkSet.Dispose() }
        [System.IO.File]::Delete($apkPath)
        [System.IO.File]::Delete($apkSetPath)
        [System.IO.Directory]::Delete($tempDir)
    }
}

function Publish-PlayBundle {
    if ($ForceOverwrite) { throw "AAB 发版目录按版本归档，不能使用 -ForceOverwrite。" }
    $distribution = if ($PlayPreview) { "play-preview" } else { "play" }
    $idKey = if ($PlayPreview) { "atlasPreviewApplicationId" } else { "atlasPlayApplicationId" }
    $packageName = [regex]::Match($ktsContent, ('val\s+' + $idKey + '\s*=\s*"([^"]*)"')).Groups[1].Value
    if (-not $packageName) { throw "请先在 app/build.gradle.kts 写入已确认的 Play 包名。" }
    $expectedFingerprint = ($ExpectedUploadCertSha256 -replace '[:\s]', '').ToLowerInvariant()
    if ($expectedFingerprint -notmatch '^[0-9a-f]{64}$') {
        throw "请用 -ExpectedUploadCertSha256 指定上传证书的 SHA-256 指纹。"
    }
    if (-not $BundletoolPath) { $BundletoolPath = $env:ATLAS_BUNDLETOOL_JAR }
    if (-not $BundletoolPath) { throw "请通过 -BundletoolPath 或 ATLAS_BUNDLETOOL_JAR 指定 bundletool-all JAR。" }
    $BundletoolPath = (Resolve-Path -LiteralPath $BundletoolPath).Path
    $java = Join-Path $JavaHome "bin/java.exe"
    $jarsigner = Join-Path $JavaHome "bin/jarsigner.exe"
    $keytool = Join-Path $JavaHome "bin/keytool.exe"
    $localeArgs = @("-J-Duser.language=en", "-J-Duser.country=US")
    $artifactName = "DeviceAtlas-v$VersionName-$VersionCode-$distribution"
    $parent = Join-Path $DistDir $distribution
    $destination = Join-Path $parent $artifactName
    if (Test-Path -LiteralPath $destination) { throw "AAB 发版目录已存在：$destination" }

    Invoke-ReleaseBuild -Task ":app:bundleRelease" -Distribution $distribution

    $buildOutputs = Join-Path $RepoRoot "app/build/$distribution/outputs"
    $bundle = Join-Path $buildOutputs "bundle/release/app-release.aab"
    $mapping = Join-Path $buildOutputs "mapping/release/mapping.txt"
    if (-not (Test-Path -LiteralPath $bundle -PathType Leaf) -or
        -not (Test-Path -LiteralPath $mapping -PathType Leaf) -or
        (Get-Item -LiteralPath $mapping).Length -eq 0) {
        throw "未找到签名 AAB 或非空的 R8 mapping.txt。"
    }

    # 上传证书可以是自签名。严格模式的 4 表示证书链警告，16 表示存在未签名条目。
    $signature = Invoke-NativeChecked -Exe $jarsigner -Arguments ($localeArgs + @("-verify", "-strict", $bundle))
    if ($signature.ExitCode -notin @(0, 4) -or $signature.Text -notmatch '(?im)^jar verified\b') {
        throw "AAB JAR 验签失败：`n$($signature.Text)"
    }
    $certificate = Invoke-NativeChecked -Exe $keytool -Arguments ($localeArgs + @("-printcert", "-jarfile", $bundle))
    $signers = [regex]::Matches($certificate.Text, '(?m)^Signer #\d+:')
    $certMatch = [regex]::Match($certificate.Text, '(?im)^\s*SHA256:\s*([0-9A-F:]{95})\s*$')
    $fingerprint = ($certMatch.Groups[1].Value -replace ':', '').ToLowerInvariant()
    if ($certificate.ExitCode -ne 0 -or $signers.Count -ne 1 -or $fingerprint -ne $expectedFingerprint) {
        throw "AAB 上传证书不匹配，或签名人数量不为 1。"
    }
    $validated = Invoke-NativeChecked -Exe $java -Arguments @("-jar", $BundletoolPath, "validate", "--bundle=$bundle")
    if ($validated.ExitCode -ne 0) { throw "bundletool validate 失败：`n$($validated.Text)" }
    $dump = Invoke-NativeChecked -Exe $java -Arguments @("-jar", $BundletoolPath, "dump", "manifest", "--bundle=$bundle", "--module=base")
    if ($dump.ExitCode -ne 0) { throw "无法读取 AAB 清单：`n$($dump.Text)" }
    [xml]$manifest = $dump.Text
    $androidNs = "http://schemas.android.com/apk/res/android"
    $root = $manifest.DocumentElement
    $sdk = $root.SelectSingleNode("uses-sdk")
    $provider = @($root.SelectNodes("application/provider") | Where-Object {
        $_.GetAttribute("name", $androidNs) -eq "rikka.shizuku.ShizukuProvider"
    })
    $forbiddenPermissions = @($root.SelectNodes("uses-permission") | Where-Object {
        $_.GetAttribute("name", $androidNs) -in @("android.permission.READ_PHONE_STATE", "android.permission.ACCESS_BACKGROUND_LOCATION")
    })
    if ($root.GetAttribute("package") -cne $packageName -or
        $root.GetAttribute("versionCode", $androidNs) -ne "$VersionCode" -or
        $root.GetAttribute("versionName", $androidNs) -cne $VersionName -or
        -not $sdk -or $sdk.GetAttribute("targetSdkVersion", $androidNs) -ne "36" -or
        $sdk.GetAttribute("minSdkVersion", $androidNs) -ne "29" -or
        $provider.Count -ne 1 -or $provider[0].GetAttribute("authorities", $androidNs) -cne "$packageName.shizuku" -or
        $forbiddenPermissions.Count -ne 0) {
        throw "AAB 清单与 Play 包名、版本、SDK、Shizuku authority 或权限配置不一致。"
    }

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [System.IO.Compression.ZipFile]::OpenRead($bundle)
    try {
        $unexpectedMetadata = @($archive.Entries | Where-Object {
            $_.FullName -match '(^|/)(DebugProbesKt\.bin|kotlin-tooling-metadata\.json)$'
        })
        if ($unexpectedMetadata.Count) { throw "AAB 包含已排除的调试元数据。" }
        $nativeLibraries = @($archive.Entries | Where-Object { $_.FullName -match '(^|/)lib/[^/]+/.+\.so$' })
        foreach ($library in $nativeLibraries) {
            if ($library.FullName -notmatch '(^|/)lib/arm64-v8a/') {
                throw "AAB 包含非 arm64-v8a 的原生库：$($library.FullName)"
            }
            Assert-Arm64ElfAlignment -Entry $library
        }
        $embeddedMapping = $archive.GetEntry("BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map")
        if (-not $embeddedMapping) { throw "AAB 未嵌入 R8 mapping。" }
        $mappingStream = $embeddedMapping.Open()
        try {
            $embeddedHash = (Get-FileHash -InputStream $mappingStream -Algorithm SHA256).Hash
        } finally {
            $mappingStream.Dispose()
        }
        if ($embeddedHash -ne (Get-FileHash -LiteralPath $mapping -Algorithm SHA256).Hash) {
            throw "AAB 内的 R8 mapping 与本次构建文件不一致。"
        }
    } finally {
        $archive.Dispose()
    }
    $splitCount = if ($nativeLibraries.Count) {
        Assert-GeneratedApkAlignment -Java $java -Bundletool $BundletoolPath -Bundle $bundle
    } else { 0 }

    [System.IO.Directory]::CreateDirectory($parent) | Out-Null
    $staging = Join-Path $parent (".tmp-" + [guid]::NewGuid().ToString("N"))
    [System.IO.Directory]::CreateDirectory($staging) | Out-Null
    $fileName = "$artifactName.aab"
    $stagedBundle = Join-Path $staging $fileName
    $stagedHash = "$stagedBundle.sha256"
    $stagedMapping = Join-Path $staging "mapping.txt"
    try {
        [System.IO.File]::Copy($bundle, $stagedBundle)
        [System.IO.File]::Copy($mapping, $stagedMapping)
        $sha = (Get-FileHash -LiteralPath $stagedBundle -Algorithm SHA256).Hash.ToLowerInvariant()
        [System.IO.File]::WriteAllText($stagedHash, "$sha  $fileName`n")
        [System.IO.Directory]::Move($staging, $destination)
    } finally {
        if (Test-Path -LiteralPath $staging) {
            foreach ($path in @($stagedBundle, $stagedHash, $stagedMapping)) { [System.IO.File]::Delete($path) }
            [System.IO.Directory]::Delete($staging)
        }
    }
    Write-Host "[Release] $packageName / targetSdk 36 / arm64 库 $($nativeLibraries.Count) 个 / 16 KB 分包校验 $splitCount 个"
    Write-Host "[Release] 上传证书 SHA-256: $fingerprint"
    Write-Host "[Release] 已归档：$destination"
    Write-Host "[Release] AAB SHA-256: $sha"
}

if ($Format -eq "AAB") {
    Publish-PlayBundle
    return
}
if ($PlayPreview -or $BundletoolPath -or $ExpectedUploadCertSha256) {
    throw "Play 参数仅用于 -Format AAB。"
}

# 3. 定位 apksigner 与 zipalign
$buildToolsRoot = Join-Path $AndroidHome "build-tools"
$apksigner = Get-ChildItem -Path $buildToolsRoot -Directory |
    Sort-Object Name -Descending |
    ForEach-Object { Join-Path $_.FullName "apksigner.bat" } |
    Where-Object { Test-Path $_ } |
    Select-Object -First 1
if (-not $apksigner) {
    throw "未在 $buildToolsRoot 下找到 apksigner.bat"
}

$zipalign = Find-Zipalign

if (-not $ExpectedApkCertSha256) {
    throw "侧载 APK 需要 -ExpectedApkCertSha256，值为签名证书 SHA-256。"
}

# 4. 保护已交付的基线 APK
$TargetApkName = "DeviceAtlas-v$VersionName-release.apk"
$TargetApkPath = Join-Path $DistDir $TargetApkName
$TargetShaPath = "$TargetApkPath.sha256"
$isBaseline = $TargetApkName -in $ProtectedApkNames
if ($isBaseline -and ((Test-Path -LiteralPath $TargetApkPath) -or (Test-Path -LiteralPath $TargetShaPath))) {
    throw "禁止输出或覆盖基线包 $TargetApkName，请先更新 app/build.gradle.kts 版本号。"
}

if ((Test-Path $TargetApkPath) -and (-not $ForceOverwrite)) {
    throw "目标文件已存在：$TargetApkPath（为防误覆盖已中止；确认覆盖请加 -ForceOverwrite）"
}

# 5. 构建与单测
Invoke-ReleaseBuild -Task ":app:assembleRelease"

$BuiltApk = Join-Path $RepoRoot "app\build\outputs\apk\release\app-release.apk"
if (-not (Test-Path $BuiltApk)) {
    throw "未找到签名后的 Release APK：$BuiltApk（请检查 ~/.gradle/gradle.properties 中的 ATLAS_* 签名配置）"
}

# 6. 【先验签、先对齐、先瘦身校验】全部通过后再复制到 dist/
Write-Host "[Release] 执行 apksigner v2+v3 签名与证书指纹校验 (--min-sdk-version 24)..." -ForegroundColor Cyan
$verifyRes = Invoke-NativeChecked -Exe $apksigner -Arguments @("verify", "--verbose", "--print-certs", "--min-sdk-version", "24", $BuiltApk)
if ($verifyRes.ExitCode -ne 0) {
    Write-Host $verifyRes.Text -ForegroundColor Red
    throw "apksigner 校验失败，已中止复制到 dist/！"
}
$verifyText = $verifyRes.Text

$certMatch = [regex]::Match($verifyText, 'Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]{64})')
if (-not $certMatch.Success) {
    Write-Host $verifyText
    throw "无法解析 Signer #1 证书 SHA-256 指纹，已中止复制到 dist/！"
}
$actualCert = $certMatch.Groups[1].Value.ToLowerInvariant()
if ($actualCert -ne $ExpectedApkCertSha256) {
    throw "证书指纹不匹配！期望=$ExpectedApkCertSha256 实际=$actualCert（严禁更换签名密钥）"
}

$v2Ok = $verifyText -match 'Verified using v2 scheme \(APK Signature Scheme v2\):\s*true'
$v3Ok = $verifyText -match 'Verified using v3 scheme \(APK Signature Scheme v3\):\s*true'
if (-not $v2Ok) { throw "APK 未通过 v2 签名校验，已中止复制到 dist/！" }
if (-not $v3Ok) { throw "APK 未通过 v3 签名校验，已中止复制到 dist/！" }
Write-Host "[Release] 证书 SHA-256 匹配且 v2/v3 签名校验通过。" -ForegroundColor Green

Write-Host "[Release] 执行 zipalign 16KB 页对齐与 4 字节对齐校验 (-c -P 16 4)..." -ForegroundColor Cyan
$alignRes = Invoke-NativeChecked -Exe $zipalign -Arguments @("-c", "-P", "16", "4", $BuiltApk)
if ($alignRes.ExitCode -ne 0) {
    Write-Host $alignRes.Text -ForegroundColor Red
    throw "zipalign 对齐校验失败，已中止复制到 dist/！"
}
Write-Host "[Release] zipalign -c -P 16 4 校验通过。" -ForegroundColor Green

# 7. 包体瘦身与调试元数据排除校验
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($BuiltApk)
try {
    $entries = @($zip.Entries | ForEach-Object { $_.FullName })
    $badAbis = @($entries | Where-Object { $_ -match '^lib/(armeabi-v7a|x86|x86_64)/' })
    $badMeta = @($entries | Where-Object { $_ -match '(^|/)DebugProbesKt\.bin$' -or $_ -match '(^|/)kotlin-tooling-metadata\.json$' })
    $arm64So = @($entries | Where-Object { $_ -match '^lib/arm64-v8a/.*\.so$' })

    if ($badAbis.Count -gt 0) {
        throw "包体校验失败：仍包含非 arm64-v8a native 库: $($badAbis -join ', ')"
    }
    if ($badMeta.Count -gt 0) {
        throw "包体校验失败：仍包含调试元数据: $($badMeta -join ', ')"
    }

    $apkBytes = (Get-Item $BuiltApk).Length
    $apkMb = [math]::Round($apkBytes / 1MB, 2)
    $dexBytes = ($zip.Entries | Where-Object { $_.FullName -like "*.dex" } | Measure-Object -Property CompressedLength -Sum).Sum
    Write-Host "[Release] 包体校验通过：$apkBytes bytes ($apkMb MB) | DEX 压缩后 $dexBytes bytes | arm64-v8a so=$($arm64So.Count)" -ForegroundColor Green
} finally {
    $zip.Dispose()
}

# 8. 所有校验全部通过后，复制到 dist/ 并生成 SHA-256
if (-not (Test-Path $DistDir)) {
    New-Item -ItemType Directory -Path $DistDir -Force | Out-Null
}
[System.IO.File]::Copy($BuiltApk, $TargetApkPath, ($ForceOverwrite.IsPresent -and -not $isBaseline))
$fileHash = (Get-FileHash -Path $TargetApkPath -Algorithm SHA256).Hash.ToLowerInvariant()
$shaLine  = "$fileHash  $TargetApkName"
[System.IO.File]::WriteAllText($TargetShaPath, "$shaLine`n", (New-Object System.Text.UTF8Encoding($false)))
Write-Host "[Release] 已发布 APK: $TargetApkPath" -ForegroundColor Green
Write-Host "[Release] SHA-256: $shaLine" -ForegroundColor Green

# 9. 输出统一安装与双空间校验命令
Write-Host ""
Write-Host "================ 发版摘要 ================" -ForegroundColor Yellow
Write-Host "版本      : v$VersionName (versionCode=$VersionCode)"
Write-Host "APK 路径  : $TargetApkPath"
Write-Host "校验文件  : $TargetShaPath"
Write-Host "文件SHA256: $fileHash"
Write-Host "证书SHA256: $actualCert (v2=true, v3=true, zipalign -P 16 4=OK)"
Write-Host ""
Write-Host "统一安装命令（OnePlus 12 / Island 双空间安全，强制 --user 0）：" -ForegroundColor Cyan
Write-Host "  adb install -r --user 0 `"$TargetApkPath`""
Write-Host "安装后核验未误装进工作空间 (User 10)：" -ForegroundColor Cyan
$legacyPackageName = [regex]::Match($ktsContent, 'val\s+atlasLegacyApplicationId\s*=\s*"([^"]+)"').Groups[1].Value
Write-Host "  adb shell pm list packages --user 0 $legacyPackageName"
Write-Host "  adb shell pm list packages --user 10 $legacyPackageName"
Write-Host "==========================================" -ForegroundColor Yellow
