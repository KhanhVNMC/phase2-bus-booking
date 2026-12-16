$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$dest = Join-Path $root 'target/pages'
$spec = Join-Path $root 'docs/openapi.json'
$api = Get-Content -LiteralPath $spec -Raw | ConvertFrom-Json -AsHashtable
if (!$api.paths.Count -or !$api.openapi.StartsWith('3.')) {
    throw 'Expected a populated OpenAPI 3 document.'
}
New-Item -ItemType Directory -Force -Path $dest | Out-Null
$extra = Get-ChildItem -LiteralPath $dest -Force | Where-Object {
    $_.PSIsContainer -or $_.LinkType -or $_.Name -notin 'index.html','openapi.json'
}
if ($extra) { throw 'Unexpected files in target/pages. Use a fresh build directory.' }
$source = & (Join-Path $PSScriptRoot 'offline.ps1')
Copy-Item -LiteralPath $source -Destination (Join-Path $dest 'index.html') -Force
Copy-Item -LiteralPath $spec -Destination (Join-Path $dest 'openapi.json') -Force
Write-Output "Pages directory: $dest"
