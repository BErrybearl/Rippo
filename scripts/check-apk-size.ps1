#Requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateNotNullOrEmpty()]
    [string]$ApkPath,

    [ValidateRange(0.0, 100000.0)]
    [double]$MaxMb = 15.0
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$bytesPerMb = 1MB
$forbiddenNativeLibraries = @(
    'libflutter.so',
    'libmpv.so',
    'libavcodec.so',
    'libffmpeg.so'
)

function Format-Size {
    param([long]$Bytes)

    $mb = $Bytes / $bytesPerMb
    $invariant = [System.Globalization.CultureInfo]::InvariantCulture
    $mbText = $mb.ToString('0.000000', $invariant)
    $byteText = $Bytes.ToString('N0', $invariant)
    return "$mbText MB ($byteText bytes)"
}

if (-not (Test-Path -LiteralPath $ApkPath -PathType Leaf)) {
    Write-Host "ERROR: APK file not found: $ApkPath"
    exit 1
}

try {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $resolvedApk = (Resolve-Path -LiteralPath $ApkPath).ProviderPath
    $apkFile = Get-Item -LiteralPath $resolvedApk
    $totalBytes = [long]$apkFile.Length

    $categoryBytes = [ordered]@{
        dex = [long]0
        lib = [long]0
        res = [long]0
        assets = [long]0
        other = [long]0
    }
    $forbiddenMatches = [System.Collections.Generic.List[string]]::new()

    $archive = [System.IO.Compression.ZipFile]::OpenRead($resolvedApk)
    try {
        foreach ($entry in $archive.Entries) {
            $entryName = $entry.FullName.Replace('\', '/')
            $entryBytes = [long]$entry.Length

            if ($entryName -match '^[^/]+\.dex$') {
                $category = 'dex'
            } elseif ($entryName.StartsWith('lib/', [System.StringComparison]::OrdinalIgnoreCase)) {
                $category = 'lib'
            } elseif ($entryName.StartsWith('res/', [System.StringComparison]::OrdinalIgnoreCase) -or
                $entryName.Equals('resources.arsc', [System.StringComparison]::OrdinalIgnoreCase)) {
                $category = 'res'
            } elseif ($entryName.StartsWith('assets/', [System.StringComparison]::OrdinalIgnoreCase)) {
                $category = 'assets'
            } else {
                $category = 'other'
            }

            $categoryBytes[$category] = [long]$categoryBytes[$category] + $entryBytes

            $leafName = [System.IO.Path]::GetFileName($entryName)
            foreach ($forbiddenLibrary in $forbiddenNativeLibraries) {
                if ($leafName.Equals($forbiddenLibrary, [System.StringComparison]::OrdinalIgnoreCase)) {
                    $forbiddenMatches.Add($entryName)
                    break
                }
            }
        }
    } finally {
        $archive.Dispose()
    }

    $limitBytes = [double]$MaxMb * $bytesPerMb
    $withinLimit = [double]$totalBytes -le $limitBytes
    $isClean = $forbiddenMatches.Count -eq 0

    $invariant = [System.Globalization.CultureInfo]::InvariantCulture
    Write-Host ("APK size: {0} (limit: {1} MB, 1 MB = 1048576 bytes)" -f (Format-Size -Bytes $totalBytes), $MaxMb.ToString('0.000000', $invariant))
    Write-Host 'Category breakdown (uncompressed ZIP contents):'
    foreach ($category in $categoryBytes.Keys) {
        Write-Host ("  {0,-6} {1}" -f "${category}:", (Format-Size -Bytes ([long]$categoryBytes[$category])))
    }

    if ($isClean) {
        Write-Host 'Forbidden native libraries: none'
    } else {
        Write-Host 'Forbidden native libraries found:'
        foreach ($match in $forbiddenMatches) {
            Write-Host "  - $match"
        }
    }

    if ($withinLimit -and $isClean) {
        Write-Host 'RESULT: PASS'
        exit 0
    }

    if (-not $withinLimit) {
        $overByMb = ([double]$totalBytes - $limitBytes) / $bytesPerMb
        Write-Host ("RESULT: FAIL - APK exceeds the configured size limit by {0} MB" -f $overByMb.ToString('0.000000', $invariant))
    } else {
        Write-Host 'RESULT: FAIL - forbidden native libraries detected'
    }
    exit 1
} catch {
    Write-Host "ERROR: Unable to inspect APK '$ApkPath' as a ZIP archive: $($_.Exception.Message)"
    exit 1
}
