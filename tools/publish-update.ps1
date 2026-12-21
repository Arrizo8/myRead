# Windows PowerShell 5.1 and PowerShell 7. No upload unless -Publish is set.
[CmdletBinding(DefaultParameterSetName = 'Text')]
param(
    [string] $Repository = 'Arrizo8/myRead',
    [Parameter(ParameterSetName = 'Text')] [string] $Changelog = '',
    [Parameter(Mandatory, ParameterSetName = 'File')] [string] $ChangelogFile,
    [string[]] $Mirrors = @(),
    [string[]] $ManifestMirrors = @(),
    [switch] $SkipBuild,
    [switch] $Publish
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$utf8 = [System.Text.UTF8Encoding]::new($false)

function Read-ProjectProperty([string] $FileName, [string] $Key) {
    $path = Join-Path $root $FileName
    if (Test-Path -LiteralPath $path -PathType Leaf) {
        $pattern = '^\s*' + [regex]::Escape($Key) + '\s*=\s*(.*)$'
        $value = Get-Content -LiteralPath $path -Encoding UTF8 |
            Where-Object { $_ -match $pattern } | Select-Object -Last 1
        if ($value -match $pattern) { return $Matches[1].Trim() }
    }
}

function Find-AndroidBuildTools {
    $sdk = Read-ProjectProperty 'local.properties' 'sdk.dir'
    if ($sdk) { $sdk = $sdk.Replace('\:', ':').Replace('\\', '\') }
    elseif ($env:ANDROID_HOME) { $sdk = $env:ANDROID_HOME }
    else { $sdk = $env:ANDROID_SDK_ROOT }
    if (!$sdk) { throw 'Set sdk.dir in local.properties or ANDROID_HOME.' }
    $tools = Get-ChildItem -LiteralPath (Join-Path $sdk 'build-tools') -Directory |
        Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
        Sort-Object { [version]$_.Name } -Descending
    foreach ($dir in $tools) {
        if ((Test-Path -LiteralPath (Join-Path $dir.FullName 'aapt.exe')) -and
            (Test-Path -LiteralPath (Join-Path $dir.FullName 'apksigner.bat'))) {
            return $dir.FullName
        }
    }
    throw 'Android SDK Build Tools with aapt and apksigner are required.'
}

function Test-ApkUpdateUrl([string] $Path, [string] $Url) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead($Path)
    try {
        foreach ($entry in $zip.Entries) {
            if ($entry.FullName -notmatch '^classes\d*\.dex$') { continue }
            $reader = [System.IO.StreamReader]::new($entry.Open(), [Text.Encoding]::ASCII, $false)
            try {
                if ($reader.ReadToEnd().Contains($Url)) { return $true }
            } finally { $reader.Dispose() }
        }
        return $false
    } finally { $zip.Dispose() }
}

if (!$Repository -or $Repository -notmatch '^[a-zA-Z0-9][a-zA-Z0-9-]*/[a-zA-Z0-9_-][a-zA-Z0-9._-]*$') {
    throw 'Specify the GitHub release destination with -Repository owner/repo.'
}
if ($ChangelogFile) { $Changelog = Get-Content -LiteralPath $ChangelogFile -Encoding UTF8 -Raw }
if ($Mirrors.Count -gt 8 -or $ManifestMirrors.Count -gt 8) { throw 'At most 8 mirrors of each kind are supported.' }
foreach ($url in @($Mirrors) + @($ManifestMirrors)) {
    $uri = $null
    if (![Uri]::TryCreate($url, [UriKind]::Absolute, [ref]$uri) -or
        $uri.Scheme -ne 'https' -or !$uri.Host -or $uri.UserInfo -or $uri.Fragment -or
        $url -match '\s|\\' -or $uri.AbsolutePath -eq '/') {
        throw 'Each mirror must be a full HTTPS file URL without credentials or a fragment.'
    }
}
if ($ManifestMirrors -match '[,"]') { throw 'Encode commas and double quotes in manifest mirror URLs.' }
if ($Publish -and !(Get-Command gh.exe -ErrorAction SilentlyContinue)) {
    throw 'Install GitHub CLI and run gh auth login before publishing.'
}

if (!$SkipBuild) {
    Push-Location -LiteralPath $root
    try {
        $gradleArgs = @("-Pmyread.updateRepository=$Repository", ':app:assembleRelease')
        if ($ManifestMirrors.Count) { $gradleArgs += "-Pmyread.updateManifestMirrors=$($ManifestMirrors -join ',')" }
        & .\gradlew.bat @gradleArgs
        if ($LASTEXITCODE -ne 0) { throw 'Gradle release build failed.' }
    } finally { Pop-Location }
}

$release = Join-Path $root 'app\build\outputs\apk\release'
$metadata = Get-Content -LiteralPath (Join-Path $release 'output-metadata.json') -Encoding UTF8 -Raw | ConvertFrom-Json
$element = $metadata.elements[0]
if ($metadata.variantName -cne 'release' -or $metadata.applicationId -cne 'com.huqp.read' -or
    $metadata.elements.Count -ne 1 -or $element.outputFile -cne 'app-release.apk') {
    throw 'Expected one signed com.huqp.read release APK. Check the signing configuration.'
}
$apk = Join-Path $release 'app-release.apk'
$code = [int]$element.versionCode
$name = [string]$element.versionName
if ($code -le 0 -or $name -cnotmatch '^[0-9][0-9A-Za-z._-]*$' -or $name -match '\.\.|\.$|\.lock$') {
    throw 'Invalid versionCode or versionName for a GitHub release tag.'
}
$tools = Find-AndroidBuildTools
$certs = & (Join-Path $tools 'apksigner.bat') verify --print-certs $apk
if ($LASTEXITCODE -ne 0 -or !$certs -or ($certs -match 'CN\s*=\s*Android Debug')) {
    throw 'APK signature verification failed or this is a debug certificate.'
}
$badging = & (Join-Path $tools 'aapt.exe') dump badging $apk
$package = $badging | Where-Object { $_ -like 'package:*' } | Select-Object -First 1
if ($LASTEXITCODE -ne 0 -or !$package -or ($badging -match '^application-debuggable') -or
    $package -cnotmatch "^package: name='com\.huqp\.read' versionCode='$code' versionName='$([regex]::Escape($name))'") {
    throw 'The APK is debuggable or its package/version differs from release metadata.'
}
$base = "https://github.com/$Repository/releases"
if (!(Test-ApkUpdateUrl $apk "$base/latest/download/update.json")) {
    throw 'The APK does not contain the expected update URL. Rebuild without -SkipBuild.'
}
foreach ($url in $ManifestMirrors) {
    if (!(Test-ApkUpdateUrl $apk $url)) { throw 'Manifest mirror not present in the APK. Rebuild without -SkipBuild.' }
}

$tag = "v$name"
$fileName = "myread-$code.apk"
$size = (Get-Item -LiteralPath $apk).Length
if ($size -le 0 -or $size -gt 256MB) { throw 'APK size is outside the supported range.' }
$sha = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash.ToLowerInvariant()
$manifest = [ordered]@{
    versionCode = $code
    versionName = $name
    apkUrl = "$base/download/$tag/$fileName"
    sha256 = $sha
    size = $size
    changelog = [string]$Changelog
    mirrors = @($Mirrors)
} | ConvertTo-Json -Depth 3
if ($utf8.GetByteCount($manifest) -gt 64KB) { throw 'The update manifest exceeds 64 KiB.' }

$dist = Join-Path $root 'dist'
$null = [IO.Directory]::CreateDirectory($dist)
$asset = Join-Path $dist $fileName
$json = Join-Path $dist 'update.json'
if (Test-Path -LiteralPath $json) {
    $previous = Get-Content -LiteralPath $json -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($previous.apkUrl -notlike "$base/download/v*/myread-*.apk" -or
        $previous.sha256 -notmatch '^[0-9a-f]{64}$' -or $previous.versionCode -gt $code) {
        throw 'Refusing to replace an unrelated or newer dist/update.json. Review it first.'
    }
}
if (!(Test-Path -LiteralPath $asset)) { [IO.File]::Copy($apk, $asset, $false) }
if ((Get-FileHash -LiteralPath $asset -Algorithm SHA256).Hash -ne $sha) {
    throw "Different file already exists at $asset. Review it or increment versionCode."
}
[IO.File]::WriteAllText($json, $manifest, $utf8)
Write-Output "Prepared $asset and $json"
Write-Output "SHA-256: $sha"
if (!$Publish) { return }

# Check the distribution repo, including tags with no release and unpublished drafts.
$repoInfo = & gh.exe api --hostname github.com "repos/$Repository" | ConvertFrom-Json
if ($LASTEXITCODE -ne 0 -or $repoInfo.visibility -ne 'public' -or $repoInfo.full_name -ne $Repository) {
    throw 'The distribution repository must exist, be public, and be accessible to gh.'
}
$refs = & gh.exe api --hostname github.com "repos/$Repository/git/matching-refs/tags/$tag" --jq '.[].ref'
if ($LASTEXITCODE -ne 0) { throw 'Could not check tags. Initialize the repository with a README first.' }
$releases = @(& gh.exe api --hostname github.com "repos/$Repository/releases" --paginate --jq '.[] | [.tag_name, .draft, .prerelease] | @tsv')
if ($LASTEXITCODE -ne 0) { throw 'Could not check releases.' }
$tags = $releases | ForEach-Object { ($_ -split '\t', 2)[0] }
if ($refs -contains "refs/tags/$tag" -or $tags -contains $tag) {
    throw "Tag or release $tag already exists. Check GitHub Releases, including drafts."
}
if ($releases -match '\tfalse\tfalse$') {
    $latest = & gh.exe api --hostname github.com "repos/$Repository/releases/latest" | ConvertFrom-Json
    if ($LASTEXITCODE -ne 0 -or !$latest.id) { throw 'Could not read the latest stable release.' }
    $feed = $latest.assets | Where-Object { $_.name -ceq 'update.json' }
    if ($feed) {
        if ($feed.size -gt 64KB) { throw 'The published update.json exceeds 64 KiB.' }
        $prior = & gh.exe api --hostname github.com "repos/$Repository/releases/assets/$($feed.id)" -H 'Accept: application/octet-stream' | ConvertFrom-Json
        if ($LASTEXITCODE -ne 0 -or [long]$prior.versionCode -le 0) {
            throw 'Could not verify versionCode in the published update.json.'
        }
        if ($code -le [long]$prior.versionCode) {
            throw "Increase versionCode. The latest release already has versionCode $($prior.versionCode)."
        }
    } else {
        Write-Warning 'No update.json on the latest release. Confirm this is the first in-app update feed.'
    }
}
$argsForGh = @('release', 'create', $tag, $asset, $json, '--repo', "github.com/$Repository",
    '--title', "MyRead $name", '--latest')
if ($Changelog) { $argsForGh += @('--notes', $Changelog) }
& gh.exe @argsForGh
if ($LASTEXITCODE -ne 0) { throw 'Publication failed. Check GitHub for a partial draft before retrying.' }
