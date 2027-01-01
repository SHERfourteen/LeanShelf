$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$vendor = Join-Path $root 'vendor/rquickjs-sys'
$patch = Join-Path $root 'patches/0003-rquickjs-sys-bindgen-headers.patch'
if (-not (Test-Path -LiteralPath $vendor)) {
    Write-Host 'Generating vendor/rquickjs-sys via cargo vendor...'
    & cargo vendor (Join-Path $vendor '..') --versioned-dirs
    if ($LASTEXITCODE -ne 0) { throw 'cargo vendor failed' }
}
if (-not (Test-Path -LiteralPath (Join-Path $vendor 'build.rs'))) {
    throw 'vendor/rquickjs-sys/build.rs not found; please run cargo vendor manually'
}
$content = [IO.File]::ReadAllText((Join-Path $vendor 'build.rs'))
if ($content -notmatch 'Local patch: make libclang find its resource headers') {
    Write-Host 'Applying local build.rs bindgen headers patch...'
    $patchLf = [IO.Path]::GetTempFileName()
    [IO.File]::WriteAllText($patchLf, ([IO.File]::ReadAllText($patch) -replace "`r"), (New-Object Text.UTF8Encoding($false)))
    git apply --directory=vendor/rquickjs-sys $patchLf
    Remove-Item -LiteralPath $patchLf -Force
    if ($LASTEXITCODE -ne 0) { throw 'git apply of build.rs patch failed' }
}
Write-Host 'vendor/rquickjs-sys ready.'
